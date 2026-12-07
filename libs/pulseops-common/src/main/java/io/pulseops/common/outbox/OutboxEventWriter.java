package io.pulseops.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes domain events into the local service outbox_events table inside the caller's DB transaction.
 */
public class OutboxEventWriter {

    private static final String INSERT_SQL = """
            INSERT INTO outbox_events
                (id, aggregate_type, aggregate_id, event_type, topic, message_key, payload, status, retry_count, created_at, traceparent)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    @Nullable
    private final Tracer tracer;
    @Nullable
    private final Propagator propagator;

    public OutboxEventWriter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this(jdbcTemplate, objectMapper, Clock.systemUTC(), null, null);
    }

    public OutboxEventWriter(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            @Nullable Tracer tracer,
            @Nullable Propagator propagator) {
        this(jdbcTemplate, objectMapper, Clock.systemUTC(), tracer, propagator);
    }

    public OutboxEventWriter(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            Clock clock,
            @Nullable Tracer tracer,
            @Nullable Propagator propagator) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.tracer = tracer;
        this.propagator = propagator;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueue(
            String aggregateType,
            String aggregateId,
            String eventType,
            String topic,
            String messageKey,
            Object eventEnvelope) {
        UUID outboxId = UUID.randomUUID();
        Instant now = Instant.now(clock);
        String payloadJson = serializeEnvelope(eventEnvelope);
        String traceparent = captureTraceparent();

        jdbcTemplate.update(
                INSERT_SQL,
                outboxId,
                aggregateType,
                aggregateId,
                eventType,
                topic,
                messageKey,
                payloadJson,
                Timestamp.from(now),
                traceparent
        );
        return outboxId;
    }

    public String currentTraceIdOrFallback(String fallback) {
        Span current = tracer != null ? tracer.currentSpan() : null;
        if (current != null && current.context() != null && current.context().traceId() != null) {
            return current.context().traceId();
        }
        return fallback;
    }

    @Nullable
    private String captureTraceparent() {
        if (tracer == null || propagator == null) {
            return null;
        }
        Span current = tracer.currentSpan();
        if (current == null || current.context() == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(current.context(), carrier, Map::put);
        return carrier.get("traceparent");
    }

    private String serializeEnvelope(Object envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event envelope", ex);
        }
    }
}
