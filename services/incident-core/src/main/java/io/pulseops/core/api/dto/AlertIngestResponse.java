package io.pulseops.core.api.dto;

import io.pulseops.core.domain.IncidentPriority;
import io.pulseops.core.domain.IncidentStatus;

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
