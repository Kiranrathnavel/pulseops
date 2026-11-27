package io.pulseops.ingestion.service;

import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.exception.DuplicateEventException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.ingestion.api.dto.AlertDetailResponse;
import io.pulseops.ingestion.api.dto.AlertIngestRequest;
import io.pulseops.ingestion.api.dto.AlertIngestResponse;
import io.pulseops.ingestion.domain.AlertEntity;
import io.pulseops.ingestion.repository.AlertRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AlertIngestionService {

    private final AlertRepository alertRepository;
    private final FingerprintService fingerprintService;
    private final KafkaTemplate<String, Object> kafkaTemplate;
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
                null
        );
        alertRepository.save(alert);

        AlertReceivedEvent eventPayload = new AlertReceivedEvent(
                alert.getId(),
                eventId,
                request.occurredAt(),
                now,
                source,
                alertName,
                request.severity(),
                fingerprint,
                labels,
                request.payload()
        );
        EventEnvelope<AlertReceivedEvent> envelope = EventEnvelope.of(
                eventId,
                AlertReceivedEvent.EVENT_TYPE,
                request.occurredAt(),
                now,
                UUID.randomUUID().toString(),
                eventPayload
        );

        publishRawAlert(fingerprint, envelope);

        return new AlertIngestResponse(
                alert.getId(),
                alert.getEventId(),
                alert.getAlertFingerprint(),
                "ACCEPTED",
                request.severity().toDefaultPriority(),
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

    private void publishRawAlert(String key, EventEnvelope<AlertReceivedEvent> envelope) {
        try {
            kafkaTemplate.send(KafkaTopics.ALERT_RAW, key, envelope).get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish alert event to Kafka topic " + KafkaTopics.ALERT_RAW, ex);
        }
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
