package io.pulseops.ingestion.api.dto;

import io.pulseops.common.domain.AlertSeverity;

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
