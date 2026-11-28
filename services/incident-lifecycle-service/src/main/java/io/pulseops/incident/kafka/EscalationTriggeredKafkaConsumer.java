package io.pulseops.incident.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.EscalationTriggeredEvent;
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
public class EscalationTriggeredKafkaConsumer {

    private static final TypeReference<EventEnvelope<EscalationTriggeredEvent>> ENVELOPE_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final IncidentService incidentService;

    @KafkaListener(topics = KafkaTopics.ESCALATION_TRIGGERED, groupId = "incident-lifecycle-cg")
    public void onEscalationTriggered(String payload) throws Exception {
        EventEnvelope<EscalationTriggeredEvent> envelope = objectMapper.readValue(payload, ENVELOPE_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message with empty payload", KafkaTopics.ESCALATION_TRIGGERED);
            return;
        }
        incidentService.applyEscalation(envelope.eventId(), envelope.traceId(), envelope.payload());
    }
}
