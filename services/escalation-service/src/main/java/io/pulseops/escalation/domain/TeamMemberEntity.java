package io.pulseops.escalation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "team_members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TeamMemberEntity {

    @EmbeddedId
    private TeamMemberId id;

    @Column(name = "tier_order", nullable = false)
    private int tierOrder;

    public static TeamMemberEntity of(UUID teamId, UUID userId, int tierOrder) {
        TeamMemberEntity entity = new TeamMemberEntity();
        entity.id = new TeamMemberId(teamId, userId);
        entity.tierOrder = tierOrder;
        return entity;
    }

    @Embeddable
    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class TeamMemberId implements Serializable {
        @Column(name = "team_id", nullable = false)
        private UUID teamId;

        @Column(name = "user_id", nullable = false)
        private UUID userId;
    }
}
