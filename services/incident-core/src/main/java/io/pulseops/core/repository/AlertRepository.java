package io.pulseops.core.repository;

import io.pulseops.core.domain.AlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AlertRepository extends JpaRepository<AlertEntity, UUID> {

    boolean existsByEventId(String eventId);

    Optional<AlertEntity> findByEventId(String eventId);
}
