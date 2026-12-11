package io.pulseops.audit.repository;

import io.pulseops.audit.domain.AuditEventEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEventEntity, UUID>, JpaSpecificationExecutor<AuditEventEntity> {

    boolean existsByTopicAndEventId(String topic, String eventId);

    @Query("SELECT DISTINCT e.traceId FROM AuditEventEntity e WHERE e.incidentId = :incidentId AND e.traceId IS NOT NULL")
    List<String> findDistinctTraceIdsByIncidentId(@Param("incidentId") UUID incidentId);

    List<AuditEventEntity> findByIncidentIdOrderByOccurredAtAscRecordedAtAsc(UUID incidentId);

    List<AuditEventEntity> findByIncidentIdOrTraceIdInOrderByOccurredAtAscRecordedAtAsc(
            UUID incidentId,
            Collection<String> traceIds
    );

    @Query("SELECT e FROM AuditEventEntity e WHERE e.occurredAt >= :startTime AND e.occurredAt <= :endTime")
    List<AuditEventEntity> findWindowForReplay(
            @Param("startTime") Instant startTime,
            @Param("endTime") Instant endTime,
            Pageable pageable
    );
}
