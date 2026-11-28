package io.pulseops.common.events;

import java.time.Instant;
import java.util.UUID;

public record NotificationFailedDlqEvent(
        UUID notificationId,
        String sourceEventId,
        UUID incidentId,
        String channel,
        String recipient,
        String errorMessage,
        int attempts,
        Instant failedAt
) {
    public static final String EVENT_TYPE = "NotificationFailedDlqEvent";
}
