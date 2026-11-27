package io.pulseops.common.events;

import java.time.Instant;

/**
 * Versioned canonical event envelope shared across Kafka topics.
 */
public record EventEnvelope<T>(
        String schemaVersion,
        String eventId,
        String eventType,
        Instant occurredAt,
        Instant producedAt,
        String traceId,
        T payload
) {
    public static final String CURRENT_SCHEMA_VERSION = "1.0";

    public static <T> EventEnvelope<T> of(
            String eventId,
            String eventType,
            Instant occurredAt,
            Instant producedAt,
            String traceId,
            T payload) {
        return new EventEnvelope<>(CURRENT_SCHEMA_VERSION, eventId, eventType, occurredAt, producedAt, traceId, payload);
    }
}
