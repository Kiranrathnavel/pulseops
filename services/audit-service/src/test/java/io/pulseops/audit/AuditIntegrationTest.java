package io.pulseops.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EscalationCancelledEvent;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.events.NotificationDispatchedEvent;
import io.pulseops.common.events.NotificationFailedDlqEvent;
import io.pulseops.audit.service.ReplayService;
import io.pulseops.common.security.GatewaySecurityHeaders;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"eureka.client.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class AuditIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    @DynamicPropertySource
    static void configureKafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void recordsAllDomainTopicsInTimelineAndIgnoresDlq() throws Exception {
        UUID incidentId = UUID.randomUUID();
        String traceId = "trace-" + incidentId;
        String fp = "e".repeat(64);
        Instant t0 = Instant.parse("2026-11-28T10:00:00Z");

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ))) {
            send(producer, KafkaTopics.ALERT_RAW, fp, EventEnvelope.of(
                    "a-1", AlertReceivedEvent.EVENT_TYPE, t0, t0, traceId,
                    new AlertReceivedEvent(UUID.randomUUID(), "a-1", t0, t0, "prometheus",
                            "DbDown", AlertSeverity.CRITICAL, fp, Map.of(), Map.of())));

            send(producer, KafkaTopics.ALERT_EVALUATED, fp, EventEnvelope.of(
                    "a-2", AlertEvaluatedEvent.EVENT_TYPE, t0.plusSeconds(1), t0.plusSeconds(1), traceId,
                    new AlertEvaluatedEvent(UUID.randomUUID(), "a-1", t0, t0.plusSeconds(1), "prometheus",
                            "DbDown", AlertSeverity.CRITICAL, fp, Map.of(), UUID.randomUUID(),
                            "db-rule", IncidentPriority.P1, 300, null)));

            send(producer, KafkaTopics.INCIDENT_CREATED, incidentId.toString(), EventEnvelope.of(
                    "a-3", IncidentCreatedEvent.EVENT_TYPE, t0.plusSeconds(2), t0.plusSeconds(2), traceId,
                    new IncidentCreatedEvent(incidentId, "a-1", fp, "[prometheus] DbDown", "prometheus",
                            "DbDown", IncidentPriority.P1, IncidentStatus.FIRING, null, t0, t0.plusSeconds(2))));

            send(producer, KafkaTopics.NOTIFICATION_DISPATCHED, incidentId.toString(), EventEnvelope.of(
                    "a-4", NotificationDispatchedEvent.EVENT_TYPE, t0.plusSeconds(3), t0.plusSeconds(3), traceId,
                    new NotificationDispatchedEvent(UUID.randomUUID(), "a-3", incidentId, "EMAIL",
                            "oncall@pulseops.local", "SENT", 1, t0.plusSeconds(3))));

            send(producer, KafkaTopics.ESCALATION_TRIGGERED, incidentId.toString(), EventEnvelope.of(
                    "a-5", EscalationTriggeredEvent.EVENT_TYPE, t0.plusSeconds(4), t0.plusSeconds(4), traceId,
                    new EscalationTriggeredEvent(UUID.randomUUID(), incidentId, "[prometheus] DbDown",
                            IncidentPriority.P1, 2, IncidentStatus.ESCALATED, UUID.randomUUID(),
                            UUID.randomUUID(), "t2@pulseops.local", null, t0.plusSeconds(4))));

            send(producer, KafkaTopics.INCIDENT_STATE_CHANGED, incidentId.toString(), EventEnvelope.of(
                    "a-6", IncidentStateChangedEvent.EVENT_TYPE, t0.plusSeconds(5), t0.plusSeconds(5), traceId,
                    new IncidentStateChangedEvent(incidentId, "[prometheus] DbDown", IncidentPriority.P1,
                            IncidentStatus.ESCALATED, IncidentStatus.ACKNOWLEDGED, "operator@pulseops.io",
                            t0.plusSeconds(5), "Acked")));

            send(producer, KafkaTopics.ESCALATION_CANCELLED, incidentId.toString(), EventEnvelope.of(
                    "a-7", EscalationCancelledEvent.EVENT_TYPE, t0.plusSeconds(6), t0.plusSeconds(6), traceId,
                    new EscalationCancelledEvent(incidentId, 1, "Incident transitioned to ACKNOWLEDGED",
                            t0.plusSeconds(6))));

            // DLQ messages must NOT be ingested by Audit Service
            send(producer, KafkaTopics.NOTIFICATION_FAILED_DLQ, incidentId.toString(), EventEnvelope.of(
                    "a-dlq", NotificationFailedDlqEvent.EVENT_TYPE, t0.plusSeconds(7), t0.plusSeconds(7), traceId,
                    new NotificationFailedDlqEvent(UUID.randomUUID(), "a-3", incidentId, "SLACK",
                            "https://slack.example/hook", "timeout", 3, t0.plusSeconds(7))));
        }

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            String response = mockMvc.perform(get("/api/v1/audit/incidents/" + incidentId + "/timeline")
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            JsonNode timeline = objectMapper.readTree(response);
            assertThat(timeline.size()).isEqualTo(7);
            assertThat(timeline.get(0).get("event_type").asText()).isEqualTo("AlertReceivedEvent");
            assertThat(timeline.get(6).get("event_type").asText()).isEqualTo("EscalationCancelledEvent");
        });

        mockMvc.perform(get("/api/v1/audit/events?topic=notification.failed.dlq")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void replaysFilteredWindowToIsolatedReplayTopicWithoutLiveNotificationSideEffects() throws Exception {
        Instant windowStart = Instant.parse("2026-11-29T12:00:00Z");
        Instant windowEnd = Instant.parse("2026-11-29T12:10:00Z");
        String promFingerprint = "p".repeat(64);
        String ddFingerprint = "d".repeat(64);
        String promEventId = "replay-prom-1";

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ))) {
            send(producer, KafkaTopics.ALERT_RAW, promFingerprint, EventEnvelope.of(
                    promEventId, AlertReceivedEvent.EVENT_TYPE, windowStart.plusSeconds(10), windowStart.plusSeconds(10),
                    "trace-replay-prom",
                    new AlertReceivedEvent(UUID.randomUUID(), promEventId, windowStart.plusSeconds(10),
                            windowStart.plusSeconds(10), "prometheus", "HighCpu", AlertSeverity.CRITICAL,
                            promFingerprint, Map.of(), Map.of())));

            send(producer, KafkaTopics.ALERT_RAW, ddFingerprint, EventEnvelope.of(
                    "replay-dd-1", AlertReceivedEvent.EVENT_TYPE, windowStart.plusSeconds(20), windowStart.plusSeconds(20),
                    "trace-replay-dd",
                    new AlertReceivedEvent(UUID.randomUUID(), "replay-dd-1", windowStart.plusSeconds(20),
                            windowStart.plusSeconds(20), "datadog", "DiskFull", AlertSeverity.HIGH,
                            ddFingerprint, Map.of(), Map.of())));
        }

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            mockMvc.perform(get("/api/v1/audit/events?topic=alert.raw")
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[?(@.event_id == '" + promEventId + "')]", hasSize(1)))
                    .andExpect(jsonPath("$.content[?(@.event_id == 'replay-dd-1')]", hasSize(1)));
        });

        String eventsJson = mockMvc.perform(get("/api/v1/audit/events?topic=alert.raw")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode promEntry = null;
        for (JsonNode item : objectMapper.readTree(eventsJson).get("content")) {
            if (promEventId.equals(item.path("event_id").asText())) {
                promEntry = item;
                break;
            }
        }
        assertThat(promEntry).withFailMessage("Missing %s in %s", promEventId, eventsJson).isNotNull();
        assertThat(promEntry.path("payload").path("payload").path("source").asText())
                .withFailMessage("Unexpected payload in stored audit event: %s", promEntry.toPrettyString())
                .isEqualTo("prometheus");

        String dryRunPayload = String.format(
                "{\"start_time\":\"%s\",\"end_time\":\"%s\",\"source_filter\":\"prometheus\",\"dry_run\":true}",
                windowStart, windowEnd);

        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dryRunPayload))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dryRunPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched_events").value(1))
                .andExpect(jsonPath("$.published_events").value(0))
                .andExpect(jsonPath("$.dry_run").value(true))
                .andExpect(jsonPath("$.notification_dispatch_disabled").value(true));

        String executePayload = String.format(
                "{\"start_time\":\"%s\",\"end_time\":\"%s\",\"source_filter\":\"prometheus\",\"dry_run\":false}",
                windowStart, windowEnd);

        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(executePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched_events").value(1))
                .andExpect(jsonPath("$.published_events").value(1))
                .andExpect(jsonPath("$.dry_run").value(false))
                .andExpect(jsonPath("$.notification_dispatch_disabled").value(true))
                .andExpect(jsonPath("$.replay_topics[0]").value("replay.alert.raw"));

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "replay-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
        ))) {
            consumer.subscribe(List.of("replay.alert.raw"));
            ConsumerRecord<String, String> replayed = Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .until(() -> {
                        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(300));
                        for (ConsumerRecord<String, String> r : records) {
                            if (r.value().contains(promEventId)) {
                                return r;
                            }
                        }
                        return null;
                    }, record -> record != null);

            assertThat(replayed.topic()).isEqualTo("replay.alert.raw");
            assertThat(new String(
                    replayed.headers().lastHeader(ReplayService.HEADER_REPLAY).value(), StandardCharsets.UTF_8))
                    .isEqualTo("true");
            assertThat(new String(
                    replayed.headers().lastHeader(ReplayService.HEADER_NOTIFICATION_SIDE_EFFECTS).value(),
                    StandardCharsets.UTF_8))
                    .isEqualTo("disabled");
        }
    }

    private void send(KafkaProducer<String, String> producer, String topic, String key, Object envelope) throws Exception {
        producer.send(new ProducerRecord<>(topic, key, objectMapper.writeValueAsString(envelope))).get();
    }
}
