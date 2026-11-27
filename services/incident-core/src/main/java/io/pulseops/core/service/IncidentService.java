package io.pulseops.core.service;

import io.pulseops.core.api.dto.AddAnnotationRequest;
import io.pulseops.core.api.dto.AnnotationResponse;
import io.pulseops.core.api.dto.IncidentResponse;
import io.pulseops.core.api.dto.IncidentSummaryResponse;
import io.pulseops.core.api.dto.UpdateIncidentRequest;
import io.pulseops.core.domain.IncidentAnnotationEntity;
import io.pulseops.core.domain.IncidentEntity;
import io.pulseops.core.domain.IncidentPriority;
import io.pulseops.core.domain.IncidentStatus;
import io.pulseops.core.exception.ResourceNotFoundException;
import io.pulseops.core.repository.IncidentAnnotationRepository;
import io.pulseops.core.repository.IncidentRepository;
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
