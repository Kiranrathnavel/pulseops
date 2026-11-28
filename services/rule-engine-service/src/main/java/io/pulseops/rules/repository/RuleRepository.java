package io.pulseops.rules.repository;

import io.pulseops.rules.domain.RuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RuleRepository extends JpaRepository<RuleEntity, UUID> {

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, UUID id);

    boolean existsByScopeAndRankAndActiveTrue(String scope, int rank);

    boolean existsByScopeAndRankAndActiveTrueAndIdNot(String scope, int rank, UUID id);

    List<RuleEntity> findAllByOrderByRankAscCreatedAtAsc();

    List<RuleEntity> findByActiveTrueOrderByRankAscCreatedAtAsc();
}
