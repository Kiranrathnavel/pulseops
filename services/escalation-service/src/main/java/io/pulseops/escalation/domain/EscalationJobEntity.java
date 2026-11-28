package io.pulseops.escalation.domain;

import io.pulseops.common.domain.IncidentPriority;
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
@Table(name = "escalation_jobs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EscalationJobEntity {

    @Id
    private UUID id;

    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;

    @Column(name = "incident_title", nullable = false, length = 255)
    private String incidentTitle;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private IncidentPriority priority;

    @Column(name = "policy_id", nullable = false)
    private UUID policyId;

    @Column(name = "tier", nullable = false)
    private int tier;

    @Column(name = "next_escalation_at", nullable = false)
    private Instant nextEscalationAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private EscalationJobStatus status;

    @Column(name = "lease_owner", length = 128)
    private String leaseOwner;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "last_triggered_at")
    private Instant lastTriggeredAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static EscalationJobEntity scheduleTier2(
            UUID incidentId,
            String incidentTitle,
            IncidentPriority priority,
            UUID policyId,
            Instant nextEscalationAt,
            Instant now) {
        EscalationJobEntity job = new EscalationJobEntity();
        job.id = UUID.randomUUID();
        job.incidentId = incidentId;
        job.incidentTitle = incidentTitle;
        job.priority = priority;
        job.policyId = policyId;
        job.tier = 2;
        job.nextEscalationAt = nextEscalationAt;
        job.status = EscalationJobStatus.PENDING;
        job.createdAt = now;
        job.updatedAt = now;
        return job;
    }

    public void claimLease(String workerId, Instant leaseUntil, Instant now) {
        this.status = EscalationJobStatus.IN_PROGRESS;
        this.leaseOwner = workerId;
        this.leaseUntil = leaseUntil;
        this.updatedAt = now;
    }

    public void advanceToTier3(Instant nextEscalationAt, Instant now) {
        this.tier = 3;
        this.status = EscalationJobStatus.PENDING;
        this.leaseOwner = null;
        this.leaseUntil = null;
        this.lastTriggeredAt = now;
        this.nextEscalationAt = nextEscalationAt;
        this.updatedAt = now;
    }

    public void markCompleted(Instant now) {
        this.status = EscalationJobStatus.COMPLETED;
        this.leaseOwner = null;
        this.leaseUntil = null;
        this.lastTriggeredAt = now;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        this.status = EscalationJobStatus.CANCELLED;
        this.leaseOwner = null;
        this.leaseUntil = null;
        this.completedAt = now;
        this.updatedAt = now;
    }
}
