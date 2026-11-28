package io.pulseops.common.events;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.UUID;

public record IncidentCreatedEvent(
        UUID incidentId,
        String sourceEventId,
        String alertFingerprint,
        String title,
        String source,
        String alertName,
        IncidentPriority priority,
        IncidentStatus status,
        UUID escalationPolicyId,
        Instant occurredAt,
        Instant createdAt
) {
    public static final String EVENT_TYPE = "IncidentCreatedEvent";
}
