package io.pulseops.escalation.repository;

import io.pulseops.escalation.domain.TeamMemberEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TeamMemberRepository extends JpaRepository<TeamMemberEntity, TeamMemberEntity.TeamMemberId> {

    List<TeamMemberEntity> findByIdTeamIdOrderByTierOrderAsc(UUID teamId);
}
