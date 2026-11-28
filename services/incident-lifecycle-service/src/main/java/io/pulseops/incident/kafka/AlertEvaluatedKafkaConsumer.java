package io.pulseops.incident.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.incident.service.IncidentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AlertEvaluatedKafkaConsumer {

    private static final TypeReference<EventEnvelope<AlertEvaluatedEvent>> ENVELOPE_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final IncidentService incidentService;

    @KafkaListener(topics = KafkaTopics.ALERT_EVALUATED, groupId = "incident-lifecycle-cg")
    public void onAlertEvaluated(String payload) throws Exception {
        EventEnvelope<AlertEvaluatedEvent> envelope = objectMapper.readValue(payload, ENVELOPE_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message with empty payload", KafkaTopics.ALERT_EVALUATED);
            return;
        }
        incidentService.createIncidentFromEvaluatedAlert(envelope.eventId(), envelope.traceId(), envelope.payload());
    }
}
