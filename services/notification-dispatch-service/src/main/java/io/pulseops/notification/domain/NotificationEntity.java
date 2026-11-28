package io.pulseops.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationEntity {

    @Id
    private UUID id;

    @Column(name = "source_event_id", nullable = false, length = 128)
    private String sourceEventId;

    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 32)
    private NotificationChannel channel;

    @Column(name = "recipient", nullable = false, length = 255)
    private String recipient;

    @Column(name = "subject", length = 255)
    private String subject;

    @Column(name = "body", nullable = false)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private NotificationStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static NotificationEntity pending(
            String sourceEventId,
            UUID incidentId,
            String eventType,
            NotificationChannel channel,
            String recipient,
            String subject,
            String body,
            Instant now) {
        NotificationEntity entity = new NotificationEntity();
        entity.id = UUID.randomUUID();
        entity.sourceEventId = sourceEventId;
        entity.incidentId = incidentId;
        entity.eventType = eventType;
        entity.channel = channel;
        entity.recipient = recipient;
        entity.subject = subject;
        entity.body = body;
        entity.status = NotificationStatus.PENDING;
        entity.attempts = 0;
        entity.createdAt = now;
        entity.updatedAt = now;
        return entity;
    }

    public void markSent(int totalAttempts, Instant now) {
        this.attempts = totalAttempts;
        this.status = NotificationStatus.SENT;
        this.lastError = null;
        this.dispatchedAt = now;
        this.updatedAt = now;
    }

    public void markFailedDlq(int totalAttempts, String errorMessage, Instant now) {
        this.attempts = totalAttempts;
        this.status = NotificationStatus.FAILED_DLQ;
        this.lastError = errorMessage;
        this.updatedAt = now;
    }
}
