package io.pulseops.ingestion.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.exception.DuplicateEventException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.ingestion.api.dto.AlertDetailResponse;
import io.pulseops.ingestion.api.dto.AlertIngestRequest;
import io.pulseops.ingestion.api.dto.AlertIngestResponse;
import io.pulseops.ingestion.domain.AlertEntity;
import io.pulseops.ingestion.repository.AlertRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AlertIngestionService {

    private final AlertRepository alertRepository;
    private final FingerprintService fingerprintService;
    private final OutboxEventWriter outboxEventWriter;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public AlertIngestionService(
            AlertRepository alertRepository,
            FingerprintService fingerprintService,
            OutboxEventWriter outboxEventWriter,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                alertRepository,
                fingerprintService,
                outboxEventWriter,
                meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new),
                Clock.systemUTC()
        );
    }

    AlertIngestionService(
            AlertRepository alertRepository,
            FingerprintService fingerprintService,
            OutboxEventWriter outboxEventWriter,
            MeterRegistry meterRegistry,
            Clock clock) {
        this.alertRepository = alertRepository;
        this.fingerprintService = fingerprintService;
        this.outboxEventWriter = outboxEventWriter;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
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
                outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString()),
                eventPayload
        );

        outboxEventWriter.enqueue(
                "Alert",
                alert.getId().toString(),
                AlertReceivedEvent.EVENT_TYPE,
                KafkaTopics.ALERT_RAW,
                fingerprint,
                envelope
        );

        Counter.builder("pulseops.alerts.ingested.total")
                .description("Total alerts accepted by alert-ingestion-service")
                .tag("source", source.toLowerCase(Locale.ROOT))
                .tag("severity", request.severity().name())
                .register(meterRegistry)
                .increment();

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
