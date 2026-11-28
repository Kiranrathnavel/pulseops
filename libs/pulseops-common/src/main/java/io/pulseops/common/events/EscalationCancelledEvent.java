package io.pulseops.common.events;

import java.time.Instant;
import java.util.UUID;

public record EscalationCancelledEvent(
        UUID incidentId,
        int cancelledJobCount,
        String reason,
        Instant cancelledAt
) {
    public static final String EVENT_TYPE = "EscalationCancelledEvent";
}
