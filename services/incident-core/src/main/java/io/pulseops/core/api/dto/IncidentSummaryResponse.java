package io.pulseops.core.api.dto;

import io.pulseops.core.domain.IncidentPriority;
import io.pulseops.core.domain.IncidentStatus;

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
