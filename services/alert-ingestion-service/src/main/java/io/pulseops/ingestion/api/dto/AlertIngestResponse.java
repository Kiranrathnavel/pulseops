package io.pulseops.ingestion.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.UUID;

public record AlertIngestResponse(
        UUID alertId,
        String eventId,
        String alertFingerprint,
        UUID incidentId,
        IncidentStatus incidentStatus,
        IncidentPriority priority,
        Instant receivedAt
) {
}
