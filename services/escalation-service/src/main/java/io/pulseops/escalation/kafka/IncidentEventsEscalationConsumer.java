package io.pulseops.escalation.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.escalation.service.EscalationJobService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class IncidentEventsEscalationConsumer {

    private static final TypeReference<EventEnvelope<IncidentCreatedEvent>> CREATED_TYPE = new TypeReference<>() {};
    private static final TypeReference<EventEnvelope<IncidentStateChangedEvent>> STATE_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final EscalationJobService escalationJobService;

    @KafkaListener(topics = KafkaTopics.INCIDENT_CREATED, groupId = "escalation-cg")
    public void onIncidentCreated(String payload) throws Exception {
        EventEnvelope<IncidentCreatedEvent> envelope = objectMapper.readValue(payload, CREATED_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message", KafkaTopics.INCIDENT_CREATED);
            return;
        }
        escalationJobService.scheduleOnIncidentCreated(envelope.eventId(), envelope.payload());
    }

    @KafkaListener(topics = KafkaTopics.INCIDENT_STATE_CHANGED, groupId = "escalation-cg")
    public void onIncidentStateChanged(String payload) throws Exception {
        EventEnvelope<IncidentStateChangedEvent> envelope = objectMapper.readValue(payload, STATE_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message", KafkaTopics.INCIDENT_STATE_CHANGED);
            return;
        }
        escalationJobService.handleIncidentStateChanged(envelope.eventId(), envelope.traceId(), envelope.payload());
    }
}
