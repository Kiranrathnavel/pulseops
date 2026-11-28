package io.pulseops.incident.repository;

import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.incident.domain.IncidentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<IncidentEntity, UUID>, JpaSpecificationExecutor<IncidentEntity> {

    List<IncidentEntity> findByStatusAndResolvedAtBefore(IncidentStatus status, Instant cutoff);
}
