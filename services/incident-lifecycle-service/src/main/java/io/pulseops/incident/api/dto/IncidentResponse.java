package io.pulseops.incident.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record IncidentResponse(
        UUID id,
        String alertFingerprint,
        String title,
        String source,
        String alertName,
        IncidentPriority priority,
        IncidentStatus status,
        String acknowledgedBy,
        Instant acknowledgedAt,
        String resolvedBy,
        Instant resolvedAt,
        Instant closedAt,
        Instant createdAt,
        Instant updatedAt,
        long version,
        List<AnnotationResponse> annotations
) {
}
