package io.pulseops.common.kafka;

import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.TimeUnit;

/**
 * Publishes canonical EventEnvelope payloads synchronously to ensure broker acknowledgment.
 */
@RequiredArgsConstructor
public class PulseOpsEventPublisher {

    private static final long PUBLISH_TIMEOUT_SECONDS = 5L;

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public void publish(String topic, String key, Object eventEnvelope) {
        try {
            kafkaTemplate.send(topic, key, eventEnvelope).get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing event to Kafka topic " + topic, ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish event to Kafka topic " + topic, ex);
        }
    }
}
