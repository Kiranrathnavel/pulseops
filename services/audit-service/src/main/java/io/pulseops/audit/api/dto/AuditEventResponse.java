package io.pulseops.audit.api.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEventResponse(
        UUID id,
        String eventId,
        String topic,
        String schemaVersion,
        String eventType,
        String traceId,
        UUID incidentId,
        String alertFingerprint,
        Instant occurredAt,
        Instant producedAt,
        Instant recordedAt,
        Map<String, Object> payload
) {
}
