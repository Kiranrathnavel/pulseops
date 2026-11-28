package io.pulseops.rules.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.rules.service.AlertEvaluationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AlertRawRuleConsumer {

    private static final TypeReference<EventEnvelope<AlertReceivedEvent>> ENVELOPE_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final AlertEvaluationService evaluationService;

    @KafkaListener(topics = KafkaTopics.ALERT_RAW, groupId = "rule-engine-cg")
    public void onAlertRaw(String payload) throws Exception {
        EventEnvelope<AlertReceivedEvent> envelope = objectMapper.readValue(payload, ENVELOPE_TYPE);
        if (envelope == null || envelope.payload() == null) {
            log.warn("Ignoring malformed {} message with empty payload", KafkaTopics.ALERT_RAW);
            return;
        }
        evaluationService.evaluateAndPublish(envelope.eventId(), envelope.traceId(), envelope.payload());
    }
}
