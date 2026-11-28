package io.pulseops.common.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Polls pending outbox_events rows and delivers them reliably to Kafka.
 */
@Slf4j
public class OutboxPublisher {

    private static final String SELECT_PENDING_SQL = """
            SELECT id, topic, message_key, payload, retry_count
            FROM outbox_events
            WHERE status = 'PENDING'
            ORDER BY created_at ASC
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

    public OutboxPublisher(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            int batchSize,
            int maxRetries,
            long sendTimeoutMs,
            Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = Math.max(1, batchSize);
        this.maxRetries = Math.max(1, maxRetries);
        this.sendTimeoutMs = Math.max(500L, sendTimeoutMs);
        this.clock = clock;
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
                            rs.getInt("retry_count")
                    ),
                    batchSize
            );

            for (PendingOutboxRow row : rows) {
                Instant now = Instant.now(clock);
                try {
                    kafkaTemplate.send(row.topic(), row.messageKey(), row.payload())
                            .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                    jdbcTemplate.update(MARK_PUBLISHED_SQL, Timestamp.from(now), row.id());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    recordRetryFailure(row, ex, now);
                    break;
                } catch (Exception ex) {
                    recordRetryFailure(row, ex, now);
                    break;
                }
            }
        });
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
            int retryCount
    ) {
    }
}
