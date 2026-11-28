package io.pulseops.escalation.repository;

import io.pulseops.escalation.domain.OncallUserEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OncallUserRepository extends JpaRepository<OncallUserEntity, UUID> {

    boolean existsByUsername(String username);
}
