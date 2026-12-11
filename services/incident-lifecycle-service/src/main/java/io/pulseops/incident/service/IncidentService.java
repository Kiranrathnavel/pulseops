package io.pulseops.incident.service;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.incident.api.dto.AddAnnotationRequest;
import io.pulseops.incident.api.dto.AnnotationResponse;
import io.pulseops.incident.api.dto.IncidentResponse;
import io.pulseops.incident.api.dto.IncidentSummaryResponse;
import io.pulseops.incident.api.dto.UpdateIncidentRequest;
import io.pulseops.incident.domain.IncidentAnnotationEntity;
import io.pulseops.incident.domain.IncidentEntity;
import io.pulseops.incident.domain.ProcessedEventEntity;
import io.pulseops.incident.repository.IncidentAnnotationRepository;
import io.pulseops.incident.repository.IncidentRepository;
import io.pulseops.incident.repository.ProcessedEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Slf4j
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final IncidentAnnotationRepository annotationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final OutboxEventWriter outboxEventWriter;
    private final int defaultDedupWindowSeconds;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public IncidentService(
            IncidentRepository incidentRepository,
            IncidentAnnotationRepository annotationRepository,
            ProcessedEventRepository processedEventRepository,
            StringRedisTemplate stringRedisTemplate,
            OutboxEventWriter outboxEventWriter,
            @Value("${pulseops.dedup.default-window-seconds:300}") int defaultDedupWindowSeconds,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                incidentRepository,
                annotationRepository,
                processedEventRepository,
                stringRedisTemplate,
                outboxEventWriter,
                defaultDedupWindowSeconds,
                meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new),
                Clock.systemUTC()
        );
    }

    IncidentService(
            IncidentRepository incidentRepository,
            IncidentAnnotationRepository annotationRepository,
            ProcessedEventRepository processedEventRepository,
            StringRedisTemplate stringRedisTemplate,
            OutboxEventWriter outboxEventWriter,
            int defaultDedupWindowSeconds,
            Clock clock) {
        this(
                incidentRepository,
                annotationRepository,
                processedEventRepository,
                stringRedisTemplate,
                outboxEventWriter,
                defaultDedupWindowSeconds,
                new SimpleMeterRegistry(),
                clock
        );
    }

    IncidentService(
            IncidentRepository incidentRepository,
            IncidentAnnotationRepository annotationRepository,
            ProcessedEventRepository processedEventRepository,
            StringRedisTemplate stringRedisTemplate,
            OutboxEventWriter outboxEventWriter,
            int defaultDedupWindowSeconds,
            MeterRegistry meterRegistry,
            Clock clock) {
        this.incidentRepository = incidentRepository;
        this.annotationRepository = annotationRepository;
        this.processedEventRepository = processedEventRepository;
        this.stringRedisTemplate = stringRedisTemplate;
        this.outboxEventWriter = outboxEventWriter;
        this.defaultDedupWindowSeconds = Math.max(defaultDedupWindowSeconds, 1);
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional
    public void createIncidentFromEvaluatedAlert(String envelopeEventId, String traceId, AlertEvaluatedEvent event) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.ALERT_EVALUATED, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        int windowSeconds = (event.dedupWindowSeconds() != null && event.dedupWindowSeconds() > 0)
                ? event.dedupWindowSeconds()
                : defaultDedupWindowSeconds;
        long windowBucket = now.getEpochSecond() / windowSeconds;
        String dedupKey = "dedup:" + event.alertFingerprint() + ":" + windowBucket;

        Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(dedupKey, "1", Duration.ofSeconds(windowSeconds));
        if (Boolean.FALSE.equals(acquired)) {
            log.info("Suppressed duplicate alert storm for fingerprint={} dedup_key={}",
                    event.alertFingerprint(), dedupKey);
            String sourceTag = event.source() != null ? event.source().trim().toLowerCase(Locale.ROOT) : "unknown";
            Counter.builder("pulseops.alerts.deduplicated.total")
                    .description("Alerts suppressed by Redis storm deduplication")
                    .tag("source", sourceTag.isEmpty() ? "unknown" : sourceTag)
                    .register(meterRegistry)
                    .increment();
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ALERT_EVALUATED, now));
            return;
        }

        try {
            IncidentPriority priority = event.assignedPriority() != null
                    ? event.assignedPriority()
                    : event.severity().toDefaultPriority();

            IncidentEntity incident = IncidentEntity.openFromAlert(
                    event.alertFingerprint(),
                    event.source(),
                    event.alertName(),
                    priority,
                    event.escalationPolicyId(),
                    now
            );
            incidentRepository.save(incident);

            Counter.builder("pulseops.incidents.created.total")
                    .description("Total unique incidents created by priority")
                    .tag("priority", priority.name())
                    .register(meterRegistry)
                    .increment();

            IncidentCreatedEvent createdEvent = new IncidentCreatedEvent(
                    incident.getId(),
                    event.eventId(),
                    incident.getAlertFingerprint(),
                    incident.getTitle(),
                    incident.getSource(),
                    incident.getAlertName(),
                    incident.getPriority(),
                    incident.getStatus(),
                    incident.getEscalationPolicyId(),
                    event.occurredAt(),
                    now
            );
            outboxEventWriter.enqueue(
                    "Incident",
                    incident.getId().toString(),
                    IncidentCreatedEvent.EVENT_TYPE,
                    KafkaTopics.INCIDENT_CREATED,
                    incident.getId().toString(),
                    EventEnvelope.of(
                            UUID.randomUUID().toString(),
                            IncidentCreatedEvent.EVENT_TYPE,
                            now,
                            now,
                            traceId != null ? traceId : UUID.randomUUID().toString(),
                            createdEvent
                    )
            );

            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ALERT_EVALUATED, now));
        } catch (RuntimeException ex) {
            deleteDedupKeyQuietly(dedupKey);
            throw ex;
        }
    }

    private void deleteDedupKeyQuietly(String dedupKey) {
        try {
            stringRedisTemplate.delete(dedupKey);
        } catch (RuntimeException redisEx) {
            log.warn("Failed compensating delete of Redis dedup_key={}", dedupKey, redisEx);
        }
    }

    @Transactional
    public void applyEscalation(String envelopeEventId, String traceId, EscalationTriggeredEvent event) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.ESCALATION_TRIGGERED, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        IncidentEntity incident = incidentRepository.findById(event.incidentId()).orElse(null);
        if (incident == null) {
            log.warn("Ignoring escalation for missing incident_id={}", event.incidentId());
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ESCALATION_TRIGGERED, now));
            return;
        }

        IncidentStatus previousStatus = incident.getStatus();
        IncidentStatus targetStatus = event.targetStatus();
        if (previousStatus == IncidentStatus.ACKNOWLEDGED
                || previousStatus == IncidentStatus.RESOLVED
                || previousStatus == IncidentStatus.CLOSED
                || !previousStatus.canTransitionTo(targetStatus)) {
            log.info("Skipping escalation for incident_id={} current_status={} target_status={}",
                    incident.getId(), previousStatus, targetStatus);
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ESCALATION_TRIGGERED, now));
            return;
        }

        incident.transitionTo(targetStatus, "escalation-service", now);
        incidentRepository.save(incident);
        enqueueStateChanged(incident, previousStatus, "escalation-service", "Tier " + event.tier() + " escalation", now, traceId);
        processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ESCALATION_TRIGGERED, now));
    }

    @Transactional
    public int autoCloseResolvedIncidents(Duration closeAfter) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(closeAfter);
        List<IncidentEntity> resolvedDue = incidentRepository
                .findByStatusAndResolvedAtBefore(IncidentStatus.RESOLVED, cutoff)
                .stream()
                .limit(100)
                .toList();
        for (IncidentEntity incident : resolvedDue) {
            IncidentStatus previousStatus = incident.getStatus();
            incident.transitionTo(IncidentStatus.CLOSED, "system", now);
            incidentRepository.save(incident);
            enqueueStateChanged(
                    incident,
                    previousStatus,
                    "system",
                    "Auto-closed after resolution window",
                    now,
                    outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString())
            );
        }
        return resolvedDue.size();
    }

    @Transactional(readOnly = true)
    public Page<IncidentSummaryResponse> listIncidents(
            IncidentStatus status,
            IncidentPriority priority,
            Pageable pageable) {
        Specification<IncidentEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (priority != null) {
                predicates.add(cb.equal(root.get("priority"), priority));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return incidentRepository.findAll(spec, pageable).map(this::toSummary);
    }

    @Transactional(readOnly = true)
    public IncidentResponse getIncident(UUID incidentId) {
        IncidentEntity incident = findIncidentOrThrow(incidentId);
        List<AnnotationResponse> annotations = annotationRepository
                .findByIncidentIdOrderByCreatedAtAsc(incidentId)
                .stream()
                .map(this::toAnnotationResponse)
                .toList();
        return toResponse(incident, annotations);
    }

    @Transactional
    public IncidentResponse updateIncident(UUID incidentId, UpdateIncidentRequest request) {
        boolean hasStatus = request.status() != null;
        boolean hasNote = request.note() != null && !request.note().isBlank();
        if (!hasStatus && !hasNote) {
            throw new IllegalArgumentException("Either status or non-blank note must be provided");
        }

        IncidentEntity incident = findIncidentOrThrow(incidentId);
        Instant now = Instant.now(clock);

        if (hasStatus) {
            IncidentStatus previousStatus = incident.getStatus();
            incident.transitionTo(request.status(), request.actor(), now);
            incidentRepository.save(incident);
            String actorName = (request.actor() == null || request.actor().isBlank()) ? "system" : request.actor().trim();
            enqueueStateChanged(
                    incident,
                    previousStatus,
                    actorName,
                    hasNote ? request.note().trim() : "Status updated via API",
                    now,
                    outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString())
            );
        }

        if (hasNote) {
            IncidentAnnotationEntity annotation = IncidentAnnotationEntity.create(
                    incident,
                    request.actor(),
                    request.note(),
                    now
            );
            annotationRepository.save(annotation);
        }

        List<AnnotationResponse> annotations = annotationRepository
                .findByIncidentIdOrderByCreatedAtAsc(incidentId)
                .stream()
                .map(this::toAnnotationResponse)
                .toList();

        return toResponse(incident, annotations);
    }

    @Transactional
    public AnnotationResponse addAnnotation(UUID incidentId, AddAnnotationRequest request) {
        IncidentEntity incident = findIncidentOrThrow(incidentId);
        IncidentAnnotationEntity annotation = IncidentAnnotationEntity.create(
                incident,
                request.actor(),
                request.note(),
                Instant.now(clock)
        );
        annotationRepository.save(annotation);
        return toAnnotationResponse(annotation);
    }

    private void enqueueStateChanged(
            IncidentEntity incident,
            IncidentStatus previousStatus,
            String changedBy,
            String reason,
            Instant now,
            String traceId) {
        IncidentStateChangedEvent stateChanged = new IncidentStateChangedEvent(
                incident.getId(),
                incident.getTitle(),
                incident.getPriority(),
                previousStatus,
                incident.getStatus(),
                changedBy,
                now,
                reason
        );
        outboxEventWriter.enqueue(
                "Incident",
                incident.getId().toString(),
                IncidentStateChangedEvent.EVENT_TYPE,
                KafkaTopics.INCIDENT_STATE_CHANGED,
                incident.getId().toString(),
                EventEnvelope.of(
                        UUID.randomUUID().toString(),
                        IncidentStateChangedEvent.EVENT_TYPE,
                        now,
                        now,
                        traceId != null ? traceId : UUID.randomUUID().toString(),
                        stateChanged
                )
        );
    }

    private IncidentEntity findIncidentOrThrow(UUID incidentId) {
        return incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", incidentId));
    }

    private IncidentSummaryResponse toSummary(IncidentEntity incident) {
        return new IncidentSummaryResponse(
                incident.getId(),
                incident.getAlertFingerprint(),
                incident.getTitle(),
                incident.getSource(),
                incident.getAlertName(),
                incident.getPriority(),
                incident.getStatus(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }

    private IncidentResponse toResponse(IncidentEntity incident, List<AnnotationResponse> annotations) {
        return new IncidentResponse(
                incident.getId(),
                incident.getAlertFingerprint(),
                incident.getTitle(),
                incident.getSource(),
                incident.getAlertName(),
                incident.getPriority(),
                incident.getStatus(),
                incident.getAcknowledgedBy(),
                incident.getAcknowledgedAt(),
                incident.getResolvedBy(),
                incident.getResolvedAt(),
                incident.getClosedAt(),
                incident.getCreatedAt(),
                incident.getUpdatedAt(),
                incident.getVersion(),
                annotations
        );
    }

    private AnnotationResponse toAnnotationResponse(IncidentAnnotationEntity entity) {
        return new AnnotationResponse(
                entity.getId(),
                entity.getAuthor(),
                entity.getNote(),
                entity.getCreatedAt()
        );
    }
}
