package io.pulseops.notification.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.notification.service.NotificationDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationKafkaConsumer {

    private static final TypeReference<EventEnvelope<IncidentCreatedEvent>> CREATED_TYPE = new TypeReference<>() {};
    private static final TypeReference<EventEnvelope<IncidentStateChangedEvent>> STATE_TYPE = new TypeReference<>() {};
    private static final TypeReference<EventEnvelope<EscalationTriggeredEvent>> ESCALATION_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final NotificationDispatchService dispatchService;

    @KafkaListener(topics = KafkaTopics.INCIDENT_CREATED, groupId = "notification-cg")
    public void onIncidentCreated(String payload) throws Exception {
        EventEnvelope<IncidentCreatedEvent> envelope = objectMapper.readValue(payload, CREATED_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message", KafkaTopics.INCIDENT_CREATED);
            return;
        }
        dispatchService.handleIncidentCreated(envelope.eventId(), envelope.traceId(), envelope.payload());
    }

    @KafkaListener(topics = KafkaTopics.INCIDENT_STATE_CHANGED, groupId = "notification-cg")
    public void onIncidentStateChanged(String payload) throws Exception {
        EventEnvelope<IncidentStateChangedEvent> envelope = objectMapper.readValue(payload, STATE_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message", KafkaTopics.INCIDENT_STATE_CHANGED);
            return;
        }
        dispatchService.handleIncidentStateChanged(envelope.eventId(), envelope.traceId(), envelope.payload());
    }

    @KafkaListener(topics = KafkaTopics.ESCALATION_TRIGGERED, groupId = "notification-cg")
    public void onEscalationTriggered(String payload) throws Exception {
        EventEnvelope<EscalationTriggeredEvent> envelope = objectMapper.readValue(payload, ESCALATION_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message", KafkaTopics.ESCALATION_TRIGGERED);
            return;
        }
        dispatchService.handleEscalationTriggered(envelope.eventId(), envelope.traceId(), envelope.payload());
    }
}
