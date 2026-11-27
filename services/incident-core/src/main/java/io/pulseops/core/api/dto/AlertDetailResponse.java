package io.pulseops.core.api.dto;

import io.pulseops.core.domain.AlertSeverity;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AlertDetailResponse(
        UUID id,
        String eventId,
        Instant occurredAt,
        Instant receivedAt,
        String source,
        String alertName,
        AlertSeverity severity,
        String alertFingerprint,
        Map<String, String> labels,
        Map<String, Object> payload,
        Map<String, Object> rawEnvelope,
        UUID incidentId
) {
}
