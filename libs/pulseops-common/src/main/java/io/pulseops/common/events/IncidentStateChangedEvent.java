package io.pulseops.common.events;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.UUID;

public record IncidentStateChangedEvent(
        UUID incidentId,
        String title,
        IncidentPriority priority,
        IncidentStatus previousStatus,
        IncidentStatus newStatus,
        String changedBy,
        Instant changedAt,
        String reason
) {
    public static final String EVENT_TYPE = "IncidentStateChangedEvent";
}
