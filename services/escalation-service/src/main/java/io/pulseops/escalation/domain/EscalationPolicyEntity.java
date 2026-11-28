package io.pulseops.escalation.domain;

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
@Table(name = "escalation_policies")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EscalationPolicyEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, unique = true, length = 150)
    private String name;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(name = "tier1_wait_seconds", nullable = false)
    private int tier1WaitSeconds;

    @Column(name = "tier2_wait_seconds", nullable = false)
    private int tier2WaitSeconds;

    @Column(name = "tier2_user_id")
    private UUID tier2UserId;

    @Column(name = "tier3_user_id")
    private UUID tier3UserId;

    @Column(name = "is_default", nullable = false)
    private boolean defaultPolicy;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static EscalationPolicyEntity create(
            String name,
            UUID teamId,
            int tier1WaitSeconds,
            int tier2WaitSeconds,
            UUID tier2UserId,
            UUID tier3UserId,
            boolean defaultPolicy,
            boolean active,
            Instant now) {
        EscalationPolicyEntity policy = new EscalationPolicyEntity();
        policy.id = UUID.randomUUID();
        policy.name = name;
        policy.teamId = teamId;
        policy.tier1WaitSeconds = tier1WaitSeconds;
        policy.tier2WaitSeconds = tier2WaitSeconds;
        policy.tier2UserId = tier2UserId;
        policy.tier3UserId = tier3UserId;
        policy.defaultPolicy = defaultPolicy;
        policy.active = active;
        policy.createdAt = now;
        policy.updatedAt = now;
        return policy;
    }

    public void update(
            String name,
            UUID teamId,
            int tier1WaitSeconds,
            int tier2WaitSeconds,
            UUID tier2UserId,
            UUID tier3UserId,
            boolean defaultPolicy,
            boolean active,
            Instant now) {
        this.name = name;
        this.teamId = teamId;
        this.tier1WaitSeconds = tier1WaitSeconds;
        this.tier2WaitSeconds = tier2WaitSeconds;
        this.tier2UserId = tier2UserId;
        this.tier3UserId = tier3UserId;
        this.defaultPolicy = defaultPolicy;
        this.active = active;
        this.updatedAt = now;
    }
}
