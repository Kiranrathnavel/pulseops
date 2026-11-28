package io.pulseops.audit.kafka;

import io.pulseops.audit.service.AuditLedgerService;
import io.pulseops.common.events.KafkaTopics;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AuditKafkaConsumer {

    private final AuditLedgerService auditLedgerService;

    @KafkaListener(
            topics = {
                    KafkaTopics.ALERT_RAW,
                    KafkaTopics.ALERT_EVALUATED,
                    KafkaTopics.INCIDENT_CREATED,
                    KafkaTopics.INCIDENT_STATE_CHANGED,
                    KafkaTopics.ESCALATION_TRIGGERED,
                    KafkaTopics.ESCALATION_CANCELLED,
                    KafkaTopics.NOTIFICATION_DISPATCHED
            },
            groupId = "audit-cg"
    )
    public void onDomainEvent(
            String payload,
            @Header(KafkaHeaders.RECEIVED_TOPIC) String topic) throws Exception {
        auditLedgerService.recordEvent(topic, payload);
    }
}
