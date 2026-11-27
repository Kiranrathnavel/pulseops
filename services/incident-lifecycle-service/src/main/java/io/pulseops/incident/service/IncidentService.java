package io.pulseops.incident.service;

import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.incident.api.dto.AddAnnotationRequest;
import io.pulseops.incident.api.dto.AnnotationResponse;
import io.pulseops.incident.api.dto.CreateIncidentFromAlertRequest;
import io.pulseops.incident.api.dto.CreateIncidentFromAlertResponse;
import io.pulseops.incident.api.dto.IncidentResponse;
import io.pulseops.incident.api.dto.IncidentSummaryResponse;
import io.pulseops.incident.api.dto.UpdateIncidentRequest;
import io.pulseops.incident.domain.IncidentAnnotationEntity;
import io.pulseops.incident.domain.IncidentEntity;
import io.pulseops.incident.repository.IncidentAnnotationRepository;
import io.pulseops.incident.repository.IncidentRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final IncidentAnnotationRepository annotationRepository;
    private final Clock clock = Clock.systemUTC();

    @Transactional
    public CreateIncidentFromAlertResponse createFromAlert(CreateIncidentFromAlertRequest request) {
        return createIncident(
                request.alertFingerprint(),
                request.source(),
                request.alertName(),
                request.severity()
        );
    }

    @Transactional
    public CreateIncidentFromAlertResponse createIncident(
            String fingerprint,
            String source,
            String alertName,
            AlertSeverity severity) {
        IncidentEntity incident = IncidentEntity.openFromAlert(
                fingerprint,
                source,
                alertName,
                severity.toDefaultPriority(),
                Instant.now(clock)
        );
        incidentRepository.save(incident);
        return new CreateIncidentFromAlertResponse(incident.getId(), incident.getStatus(), incident.getPriority());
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
            incident.transitionTo(request.status(), request.actor(), now);
            incidentRepository.save(incident);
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
