package io.pulseops.incident;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.incident.service.IncidentService;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "pulseops.outbox.poll-interval-ms=200",
        "pulseops.incident.auto-close.scheduler-enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
class IncidentLifecycleIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void configureDependencies(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private IncidentService incidentService;

    @Test
    void deduplicatesAlertStormManagesLifecycleAndPublishesDomainEvents() throws Exception {
        mockMvc.perform(get("/api/v1/incidents"))
                .andExpect(status().isUnauthorized());

        String fpA = "a".repeat(64);
        String fpB = "b".repeat(64);

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ));
             KafkaConsumer<String, String> eventConsumer = new KafkaConsumer<>(Map.of(
                     ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                     ConsumerConfig.GROUP_ID_CONFIG, "lifecycle-verifier",
                     ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                     ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                     ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
             ))) {
            eventConsumer.subscribe(List.of(KafkaTopics.INCIDENT_CREATED, KafkaTopics.INCIDENT_STATE_CHANGED));

            // Fire 10 rapid alerts with distinct event_ids for fpA -> Redis SETNX suppresses 9
            for (int i = 0; i < 10; i++) {
                String evtId = "evt-storm-" + i;
                AlertEvaluatedEvent alert = new AlertEvaluatedEvent(
                        UUID.randomUUID(), evtId, Instant.now(), Instant.now(),
                        "prometheus", "HighLatency", AlertSeverity.CRITICAL, fpA,
                        Map.of("service", "checkout"), UUID.randomUUID(), "crit-rule",
                        IncidentPriority.P1, 300, null
                );
                String json = objectMapper.writeValueAsString(EventEnvelope.of(
                        evtId, AlertEvaluatedEvent.EVENT_TYPE, Instant.now(), Instant.now(),
                        UUID.randomUUID().toString(), alert));
                producer.send(new ProducerRecord<>(KafkaTopics.ALERT_EVALUATED, fpA, json)).get();
            }

            // Fire 1 alert with distinct fingerprint fpB -> must create a 2nd incident
            AlertEvaluatedEvent distinctAlert = new AlertEvaluatedEvent(
                    UUID.randomUUID(), "evt-distinct-1", Instant.now(), Instant.now(),
                    "prometheus", "QueueBacklog", AlertSeverity.HIGH, fpB,
                    Map.of("service", "worker"), UUID.randomUUID(), "high-rule",
                    IncidentPriority.P2, 300, null
            );
            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_EVALUATED, fpB, objectMapper.writeValueAsString(
                    EventEnvelope.of("evt-distinct-1", AlertEvaluatedEvent.EVENT_TYPE, Instant.now(),
                            Instant.now(), UUID.randomUUID().toString(), distinctAlert)))).get();

            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                MvcResult listResult = mockMvc.perform(get("/api/v1/incidents")
                                .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                                .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                        .andExpect(status().isOk())
                        .andReturn();
                JsonNode page = objectMapper.readTree(listResult.getResponse().getContentAsString());
                assertThat(page.get("content").size()).isEqualTo(2);
            });

            assertThat(redisTemplate.keys("dedup:" + fpA + ":*")).isNotEmpty();

            MvcResult p1List = mockMvc.perform(get("/api/v1/incidents?priority=P1")
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.length()").value(1))
                    .andExpect(jsonPath("$.content[0].status").value("FIRING"))
                    .andReturn();

            String incidentId = objectMapper.readTree(p1List.getResponse().getContentAsString())
                    .get("content").get(0).get("id").asText();

            // Trigger escalation FIRING -> ESCALATED via Kafka
            EscalationTriggeredEvent escEvent = new EscalationTriggeredEvent(
                    UUID.randomUUID(), UUID.fromString(incidentId), "[prometheus] HighLatency",
                    IncidentPriority.P1, 2, IncidentStatus.ESCALATED, UUID.randomUUID(),
                    UUID.randomUUID(), "tier2@pulseops.io", null, Instant.now()
            );
            producer.send(new ProducerRecord<>(KafkaTopics.ESCALATION_TRIGGERED, incidentId,
                    objectMapper.writeValueAsString(EventEnvelope.of(
                            "esc-evt-1", EscalationTriggeredEvent.EVENT_TYPE, Instant.now(),
                            Instant.now(), UUID.randomUUID().toString(), escEvent)))).get();

            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                    mockMvc.perform(get("/api/v1/incidents/" + incidentId)
                                    .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                                    .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.status").value("ESCALATED"))
            );

            mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"ACKNOWLEDGED\",\"note\":\"Investigating latency\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                    .andExpect(jsonPath("$.acknowledged_by").value("operator@pulseops.io"))
                    .andExpect(jsonPath("$.annotations.length()").value(1));

            mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"CLOSED\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

            mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"RESOLVED\",\"note\":\"Mitigation verified\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RESOLVED"))
                    .andExpect(jsonPath("$.resolved_at").isNotEmpty());

            int autoClosed = incidentService.autoCloseResolvedIncidents(Duration.ZERO);
            assertThat(autoClosed).isEqualTo(1);

            mockMvc.perform(get("/api/v1/incidents/" + incidentId)
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CLOSED"));

            List<ConsumerRecord<String, String>> emitted = new ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = eventConsumer.poll(Duration.ofMillis(500));
                batch.forEach(emitted::add);
                long createdCount = emitted.stream().filter(r -> r.topic().equals(KafkaTopics.INCIDENT_CREATED)).count();
                long stateCount = emitted.stream().filter(r -> r.topic().equals(KafkaTopics.INCIDENT_STATE_CHANGED)).count();
                boolean closedPublished = emitted.stream()
                        .filter(r -> r.topic().equals(KafkaTopics.INCIDENT_STATE_CHANGED))
                        .anyMatch(r -> r.value().contains("\"CLOSED\""));
                assertThat(createdCount).isEqualTo(2);
                assertThat(stateCount).isGreaterThanOrEqualTo(4);
                assertThat(closedPublished).isTrue();
            });
        }
    }
}
