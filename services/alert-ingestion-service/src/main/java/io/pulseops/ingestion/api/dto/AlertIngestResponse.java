package io.pulseops.ingestion.api.dto;

import io.pulseops.common.domain.IncidentPriority;

import java.time.Instant;
import java.util.UUID;

public record AlertIngestResponse(
        UUID alertId,
        String eventId,
        String alertFingerprint,
        String status,
        IncidentPriority priority,
        Instant receivedAt
) {
}
