package io.pulseops.incident.repository;

import io.pulseops.incident.domain.IncidentAnnotationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IncidentAnnotationRepository extends JpaRepository<IncidentAnnotationEntity, UUID> {

    List<IncidentAnnotationEntity> findByIncidentIdOrderByCreatedAtAsc(UUID incidentId);
}
