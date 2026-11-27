package io.pulseops.ingestion.repository;

import io.pulseops.ingestion.domain.AlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AlertRepository extends JpaRepository<AlertEntity, UUID> {

    boolean existsByEventId(String eventId);
}
