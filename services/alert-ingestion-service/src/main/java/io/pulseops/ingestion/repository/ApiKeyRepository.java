package io.pulseops.ingestion.repository;

import io.pulseops.ingestion.domain.ApiKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKeyEntity, UUID> {

    boolean existsByName(String name);

    Optional<ApiKeyEntity> findByKeyPrefixAndActiveTrue(String keyPrefix);
}
