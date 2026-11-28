package io.pulseops.escalation.repository;

import io.pulseops.escalation.domain.TeamEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TeamRepository extends JpaRepository<TeamEntity, UUID> {

    boolean existsByName(String name);
}
