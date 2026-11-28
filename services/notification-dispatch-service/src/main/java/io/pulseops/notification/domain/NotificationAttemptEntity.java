package io.pulseops.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notification_attempts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationAttemptEntity {

    @Id
    private UUID id;

    @Column(name = "notification_id", nullable = false)
    private UUID notificationId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "attempted_at", nullable = false)
    private Instant attemptedAt;

    public static NotificationAttemptEntity record(
            UUID notificationId,
            int attemptNumber,
            boolean success,
            String errorMessage,
            Instant now) {
        NotificationAttemptEntity entity = new NotificationAttemptEntity();
        entity.id = UUID.randomUUID();
        entity.notificationId = notificationId;
        entity.attemptNumber = attemptNumber;
        entity.status = success ? "SUCCESS" : "FAILED";
        entity.errorMessage = errorMessage;
        entity.attemptedAt = now;
        return entity;
    }
}
