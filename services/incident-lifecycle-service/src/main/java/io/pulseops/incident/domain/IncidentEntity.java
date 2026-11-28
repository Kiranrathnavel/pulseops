package io.pulseops.incident.domain;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.exception.InvalidStateTransitionException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "incidents")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentEntity {

    @Id
    private UUID id;

    @Column(name = "alert_fingerprint", nullable = false, length = 64)
    private String alertFingerprint;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "source", nullable = false, length = 100)
    private String source;

    @Column(name = "alert_name", nullable = false, length = 200)
    private String alertName;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private IncidentPriority priority;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private IncidentStatus status;

    @Column(name = "acknowledged_by", length = 128)
    private String acknowledgedBy;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "resolved_by", length = 128)
    private String resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "escalation_policy_id")
    private UUID escalationPolicyId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static IncidentEntity openFromAlert(
            String alertFingerprint,
            String source,
            String alertName,
            IncidentPriority priority,
            UUID escalationPolicyId,
            Instant now) {
        IncidentEntity incident = new IncidentEntity();
        incident.id = UUID.randomUUID();
        incident.alertFingerprint = alertFingerprint;
        incident.source = source;
        incident.alertName = alertName;
        incident.title = buildTitle(source, alertName);
        incident.priority = priority;
        incident.escalationPolicyId = escalationPolicyId;
        incident.status = IncidentStatus.FIRING;
        incident.createdAt = now;
        incident.updatedAt = now;
        return incident;
    }

    public void transitionTo(IncidentStatus target, String actor, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new InvalidStateTransitionException(status, target);
        }
        this.status = target;
        this.updatedAt = now;
        String effectiveActor = (actor == null || actor.isBlank()) ? "system" : actor.trim();

        switch (target) {
            case ACKNOWLEDGED -> {
                this.acknowledgedBy = effectiveActor;
                this.acknowledgedAt = now;
            }
            case RESOLVED -> {
                this.resolvedBy = effectiveActor;
                this.resolvedAt = now;
            }
            case CLOSED -> this.closedAt = now;
            case ESCALATED, CRITICAL, FIRING -> {
                // Advanced by Escalation events in later phases.
            }
        }
    }

    private static String buildTitle(String source, String alertName) {
        String raw = "[" + source + "] " + alertName;
        return raw.length() <= 255 ? raw : raw.substring(0, 255);
    }
}
