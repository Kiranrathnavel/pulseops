package io.pulseops.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Writes domain events into the local service outbox_events table inside the caller's DB transaction.
 */
@RequiredArgsConstructor
public class OutboxEventWriter {

    private static final String INSERT_SQL = """
            INSERT INTO outbox_events
                (id, aggregate_type, aggregate_id, event_type, topic, message_key, payload, status, retry_count, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxEventWriter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this(jdbcTemplate, objectMapper, Clock.systemUTC());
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

        jdbcTemplate.update(
                INSERT_SQL,
                outboxId,
                aggregateType,
                aggregateId,
                eventType,
                topic,
                messageKey,
                payloadJson,
                Timestamp.from(now)
        );
        return outboxId;
    }

    private String serializeEnvelope(Object envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event envelope", ex);
        }
    }
}
