package io.pulseops.escalation.repository;

import io.pulseops.escalation.domain.EscalationPolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EscalationPolicyRepository extends JpaRepository<EscalationPolicyEntity, UUID> {

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, UUID id);

    boolean existsByDefaultPolicyTrue();

    boolean existsByDefaultPolicyTrueAndIdNot(UUID id);

    Optional<EscalationPolicyEntity> findFirstByDefaultPolicyTrueAndActiveTrue();
}
