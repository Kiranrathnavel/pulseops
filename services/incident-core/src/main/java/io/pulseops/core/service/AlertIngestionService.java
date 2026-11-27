package io.pulseops.core.service;

import io.pulseops.core.api.dto.AlertDetailResponse;
import io.pulseops.core.api.dto.AlertIngestRequest;
import io.pulseops.core.api.dto.AlertIngestResponse;
import io.pulseops.core.domain.AlertEntity;
import io.pulseops.core.domain.IncidentEntity;
import io.pulseops.core.exception.DuplicateEventException;
import io.pulseops.core.exception.ResourceNotFoundException;
import io.pulseops.core.repository.AlertRepository;
import io.pulseops.core.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AlertIngestionService {

    private final AlertRepository alertRepository;
    private final IncidentRepository incidentRepository;
    private final FingerprintService fingerprintService;
    private final Clock clock = Clock.systemUTC();

    @Transactional
    public AlertIngestResponse ingest(AlertIngestRequest request) {
        String eventId = request.eventId().trim();
        if (alertRepository.existsByEventId(eventId)) {
            throw new DuplicateEventException(eventId);
        }

        Instant now = Instant.now(clock);
        String source = request.source().trim();
        String alertName = request.alertName().trim();
        Map<String, String> labels = request.labels() == null ? Map.of() : request.labels();

        String fingerprint = fingerprintService.computeFingerprint(source, alertName, labels);

        IncidentEntity incident = IncidentEntity.openFromAlert(
                fingerprint,
                source,
                alertName,
                request.severity().toDefaultPriority(),
                now
        );
        incidentRepository.save(incident);

        Map<String, Object> rawEnvelope = buildRawEnvelope(eventId, request, source, alertName, labels);

        AlertEntity alert = AlertEntity.create(
                eventId,
                request.occurredAt(),
                now,
                source,
                alertName,
                request.severity(),
                fingerprint,
                labels,
                request.payload(),
                rawEnvelope,
                incident
        );
        alertRepository.save(alert);

        return new AlertIngestResponse(
                alert.getId(),
                alert.getEventId(),
                alert.getAlertFingerprint(),
                incident.getId(),
                incident.getStatus(),
                incident.getPriority(),
                alert.getReceivedAt()
        );
    }

    @Transactional(readOnly = true)
    public AlertDetailResponse getAlert(UUID alertId) {
        AlertEntity alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert", alertId));

        UUID incidentId = alert.getIncident() != null ? alert.getIncident().getId() : null;
        return new AlertDetailResponse(
                alert.getId(),
                alert.getEventId(),
                alert.getOccurredAt(),
                alert.getReceivedAt(),
                alert.getSource(),
                alert.getAlertName(),
                alert.getSeverity(),
                alert.getAlertFingerprint(),
                alert.getLabels(),
                alert.getPayload(),
                alert.getRawEnvelope(),
                incidentId
        );
    }

    private Map<String, Object> buildRawEnvelope(
            String eventId,
            AlertIngestRequest request,
            String source,
            String alertName,
            Map<String, String> labels) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", eventId);
        envelope.put("occurred_at", request.occurredAt().toString());
        envelope.put("source", source);
        envelope.put("alert_name", alertName);
        envelope.put("severity", request.severity().name());
        envelope.put("labels", labels);
        if (request.payload() != null) {
            envelope.put("payload", request.payload());
        }
        return envelope;
    }
}
