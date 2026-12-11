package io.pulseops.common.outbox;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.functions.CheckedRunnable;
import io.github.resilience4j.retry.Retry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Polls pending outbox_events rows and delivers them reliably to Kafka while preserving trace context.
 */
@Slf4j
public class OutboxPublisher {

    private static final String SELECT_PENDING_SQL = """
            SELECT id, topic, message_key, payload, retry_count, traceparent
            FROM outbox_events
            WHERE status = 'PENDING'
            ORDER BY retry_count ASC, created_at ASC
            FOR UPDATE SKIP LOCKED
            LIMIT ?
            """;

    private static final String MARK_PUBLISHED_SQL = """
            UPDATE outbox_events
            SET status = 'PUBLISHED', published_at = ?, last_error = NULL
            WHERE id = ?
            """;

    private static final String RECORD_FAILURE_SQL = """
            UPDATE outbox_events
            SET retry_count = ?, status = ?, last_error = ?, failed_at = ?
            WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int batchSize;
    private final int maxRetries;
    private final long sendTimeoutMs;
    private final Clock clock;
    @Nullable
    private final Tracer tracer;
    @Nullable
    private final Propagator propagator;
    @Nullable
    private final Retry outboxRetry;
    @Nullable
    private final CircuitBreaker outboxCircuitBreaker;

    public OutboxPublisher(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            int batchSize,
            int maxRetries,
            long sendTimeoutMs,
            Clock clock) {
        this(jdbcTemplate, transactionTemplate, kafkaTemplate, batchSize, maxRetries, sendTimeoutMs, clock, null, null, null, null);
    }

    public OutboxPublisher(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            int batchSize,
            int maxRetries,
            long sendTimeoutMs,
            Clock clock,
            @Nullable Tracer tracer,
            @Nullable Propagator propagator) {
        this(jdbcTemplate, transactionTemplate, kafkaTemplate, batchSize, maxRetries, sendTimeoutMs, clock, tracer, propagator, null, null);
    }

    public OutboxPublisher(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            int batchSize,
            int maxRetries,
            long sendTimeoutMs,
            Clock clock,
            @Nullable Tracer tracer,
            @Nullable Propagator propagator,
            @Nullable Retry outboxRetry,
            @Nullable CircuitBreaker outboxCircuitBreaker) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = Math.max(1, batchSize);
        this.maxRetries = Math.max(1, maxRetries);
        this.sendTimeoutMs = Math.max(500L, sendTimeoutMs);
        this.clock = clock;
        this.tracer = tracer;
        this.propagator = propagator;
        this.outboxRetry = outboxRetry;
        this.outboxCircuitBreaker = outboxCircuitBreaker;
    }

    @Scheduled(fixedDelayString = "${pulseops.outbox.poll-interval-ms:500}")
    public void publishPendingBatch() {
        transactionTemplate.executeWithoutResult(status -> {
            List<PendingOutboxRow> rows = jdbcTemplate.query(
                    SELECT_PENDING_SQL,
                    (rs, rowNum) -> new PendingOutboxRow(
                            rs.getObject("id", UUID.class),
                            rs.getString("topic"),
                            rs.getString("message_key"),
                            rs.getString("payload"),
                            rs.getInt("retry_count"),
                            rs.getString("traceparent")
                    ),
                    batchSize
            );

            for (PendingOutboxRow row : rows) {
                Instant now = Instant.now(clock);
                try {
                    sendWithTraceContext(row);
                    jdbcTemplate.update(MARK_PUBLISHED_SQL, Timestamp.from(now), row.id());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    recordRetryFailure(row, ex, now);
                    break;
                } catch (CallNotPermittedException ex) {
                    recordRetryFailure(row, ex, now);
                    break;
                } catch (Exception ex) {
                    recordRetryFailure(row, ex, now);
                    if (outboxCircuitBreaker != null
                            && outboxCircuitBreaker.getState() == CircuitBreaker.State.OPEN) {
                        break;
                    }
                }
            }
        });
    }

    private void sendWithTraceContext(PendingOutboxRow row) throws Exception {
        String traceparent = row.traceparent();
        if (traceparent == null || traceparent.isBlank()) {
            executeWithResilience(() -> kafkaTemplate.send(row.topic(), row.messageKey(), row.payload())
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS));
            return;
        }

        ProducerRecord<String, String> record = new ProducerRecord<>(row.topic(), row.messageKey(), row.payload());

        if (tracer != null && propagator != null) {
            Map<String, String> carrier = Map.of("traceparent", traceparent);
            Span span = propagator.extract(carrier, Map::get)
                    .name("outbox.publish")
                    .kind(Span.Kind.PRODUCER)
                    .tag("messaging.destination.name", row.topic())
                    .start();
            try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
                executeWithResilience(() -> kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS));
            } catch (Exception ex) {
                span.error(ex);
                throw ex;
            } finally {
                span.end();
            }
            return;
        }

        record.headers().add(new RecordHeader("traceparent", traceparent.getBytes(StandardCharsets.UTF_8)));
        executeWithResilience(() -> kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS));
    }

    private void executeWithResilience(CheckedRunnable brokerSend) throws Exception {
        CheckedRunnable guarded = brokerSend;
        if (outboxCircuitBreaker != null) {
            guarded = CircuitBreaker.decorateCheckedRunnable(outboxCircuitBreaker, guarded);
        }
        if (outboxRetry != null) {
            guarded = Retry.decorateCheckedRunnable(outboxRetry, guarded);
        }
        try {
            guarded.run();
        } catch (Exception ex) {
            throw ex;
        } catch (Throwable throwable) {
            throw new IllegalStateException("Unexpected error publishing outbox event to Kafka", throwable);
        }
    }

    private void recordRetryFailure(PendingOutboxRow row, Exception ex, Instant now) {
        int nextRetry = row.retryCount() + 1;
        boolean exhausted = nextRetry >= maxRetries;
        String nextStatus = exhausted ? "FAILED" : "PENDING";
        Timestamp failedAt = exhausted ? Timestamp.from(now) : null;
        String error = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        if (error.length() > 1000) {
            error = error.substring(0, 1000);
        }

        jdbcTemplate.update(RECORD_FAILURE_SQL, nextRetry, nextStatus, error, failedAt, row.id());
        if (exhausted) {
            log.error("Outbox event id={} topic={} marked FAILED after {} attempts: {}",
                    row.id(), row.topic(), nextRetry, error);
        } else {
            log.warn("Outbox delivery deferred for id={} topic={} attempt={}: {}",
                    row.id(), row.topic(), nextRetry, error);
        }
    }

    public record PendingOutboxRow(
            UUID id,
            String topic,
            String messageKey,
            String payload,
            int retryCount,
            String traceparent
    ) {
        public PendingOutboxRow(UUID id, String topic, String messageKey, String payload, int retryCount) {
            this(id, topic, messageKey, payload, retryCount, null);
        }
    }
}
