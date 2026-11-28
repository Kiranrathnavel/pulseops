package io.pulseops.notification.api.dto;

import io.pulseops.notification.domain.NotificationChannel;
import io.pulseops.notification.domain.NotificationStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        String sourceEventId,
        UUID incidentId,
        String eventType,
        NotificationChannel channel,
        String recipient,
        String subject,
        String body,
        NotificationStatus status,
        int attempts,
        String lastError,
        Instant dispatchedAt,
        Instant createdAt,
        Instant updatedAt,
        List<NotificationAttemptResponse> attemptHistory
) {
    public record NotificationAttemptResponse(
            UUID id,
            int attemptNumber,
            String status,
            String errorMessage,
            Instant attemptedAt
    ) {
    }
}
