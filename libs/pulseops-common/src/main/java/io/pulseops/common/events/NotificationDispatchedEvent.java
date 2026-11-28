package io.pulseops.common.events;

import java.time.Instant;
import java.util.UUID;

public record NotificationDispatchedEvent(
        UUID notificationId,
        String sourceEventId,
        UUID incidentId,
        String channel,
        String recipient,
        String status,
        int attempts,
        Instant dispatchedAt
) {
    public static final String EVENT_TYPE = "NotificationDispatchedEvent";
}
