package io.pulseops.escalation.repository;

import io.pulseops.escalation.domain.EscalationJobEntity;
import io.pulseops.escalation.domain.EscalationJobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EscalationJobRepository extends JpaRepository<EscalationJobEntity, UUID> {

    @Query(value = """
            SELECT id FROM escalation_jobs
            WHERE (status = 'PENDING' AND next_escalation_at <= :now)
               OR (status = 'IN_PROGRESS' AND lease_until <= :now)
            ORDER BY next_escalation_at ASC
            FOR UPDATE SKIP LOCKED
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> lockDueJobIds(@Param("now") Instant now, @Param("batchSize") int batchSize);

    List<EscalationJobEntity> findByIncidentIdAndStatusIn(UUID incidentId, Collection<EscalationJobStatus> statuses);

    List<EscalationJobEntity> findByIncidentIdOrderByCreatedAtDesc(UUID incidentId);

    boolean existsByIncidentIdAndStatusIn(UUID incidentId, Collection<EscalationJobStatus> statuses);
}
