package io.pulseops.ingestion.service;

import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.exception.DuplicateEventException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.ingestion.api.dto.AlertDetailResponse;
import io.pulseops.ingestion.api.dto.AlertIngestRequest;
import io.pulseops.ingestion.api.dto.AlertIngestResponse;
import io.pulseops.ingestion.domain.AlertEntity;
import io.pulseops.ingestion.repository.AlertRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class AlertIngestionService {

    private final AlertRepository alertRepository;
    private final FingerprintService fingerprintService;
    private final RestClient incidentLifecycleClient;
    private final Clock clock = Clock.systemUTC();

    public AlertIngestionService(
            AlertRepository alertRepository,
            FingerprintService fingerprintService,
            RestClient.Builder loadBalancedRestClientBuilder,
            @Value("${pulseops.services.incident-lifecycle-url:http://incident-lifecycle-service}") String lifecycleBaseUrl) {
        this.alertRepository = alertRepository;
        this.fingerprintService = fingerprintService;
        this.incidentLifecycleClient = loadBalancedRestClientBuilder.baseUrl(lifecycleBaseUrl).build();
    }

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

        CreateIncidentResponse incident = incidentLifecycleClient.post()
                .uri("/internal/v1/incidents")
                .body(new CreateIncidentRequest(fingerprint, source, alertName, request.severity()))
                .retrieve()
                .body(CreateIncidentResponse.class);

        if (incident == null) {
            throw new IllegalStateException("Incident Lifecycle Service returned empty response");
        }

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
                incident.incidentId()
        );
        alertRepository.save(alert);

        return new AlertIngestResponse(
                alert.getId(),
                alert.getEventId(),
                alert.getAlertFingerprint(),
                incident.incidentId(),
                incident.incidentStatus(),
                incident.priority(),
                alert.getReceivedAt()
        );
    }

    @Transactional(readOnly = true)
    public AlertDetailResponse getAlert(UUID alertId) {
        AlertEntity alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert", alertId));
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
                alert.getIncidentId()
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

    private record CreateIncidentRequest(
            String alertFingerprint,
            String source,
            String alertName,
            AlertSeverity severity
    ) {
    }

    private record CreateIncidentResponse(
            UUID incidentId,
            IncidentStatus incidentStatus,
            IncidentPriority priority
    ) {
    }
}
