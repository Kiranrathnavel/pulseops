package io.pulseops.incident.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.UUID;

public record IncidentSummaryResponse(
        UUID id,
        String alertFingerprint,
        String title,
        String source,
        String alertName,
        IncidentPriority priority,
        IncidentStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
