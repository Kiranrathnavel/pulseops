package io.pulseops.incident;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.security.GatewaySecurityHeaders;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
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
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"eureka.client.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class IncidentLifecycleIntegrationTest {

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
    void consumesAlertRawFromKafkaIdempotentlyAndManagesIncidentLifecycle() throws Exception {
        mockMvc.perform(get("/api/v1/incidents"))
                .andExpect(status().isUnauthorized());

        String fingerprint = "a".repeat(64);
        AlertReceivedEvent alertEvent = new AlertReceivedEvent(
                UUID.randomUUID(),
                "evt-lifecycle-001",
                Instant.parse("2026-11-27T13:10:00Z"),
                Instant.now(),
                "prometheus",
                "HighLatency",
                AlertSeverity.CRITICAL,
                fingerprint,
                Map.of("service", "checkout"),
                Map.of("p99_ms", 1200)
        );
        EventEnvelope<AlertReceivedEvent> envelope = EventEnvelope.of(
                "evt-lifecycle-001",
                AlertReceivedEvent.EVENT_TYPE,
                alertEvent.occurredAt(),
                Instant.now(),
                UUID.randomUUID().toString(),
                alertEvent
        );
        String json = objectMapper.writeValueAsString(envelope);

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ))) {
            // Send the same event twice to verify processed_events consumer idempotency
            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_RAW, fingerprint, json)).get();
            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_RAW, fingerprint, json)).get();
        }

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            MvcResult listResult = mockMvc.perform(get("/api/v1/incidents")
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode page = objectMapper.readTree(listResult.getResponse().getContentAsString());
            assertThat(page.get("content").size()).isEqualTo(1);
        });

        MvcResult listResult = mockMvc.perform(get("/api/v1/incidents")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("FIRING"))
                .andExpect(jsonPath("$.content[0].priority").value("P1"))
                .andReturn();

        String incidentId = objectMapper.readTree(listResult.getResponse().getContentAsString())
                .get("content").get(0).get("id").asText();

        mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACKNOWLEDGED\"}"))
                .andExpect(status().isForbidden());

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
    }
}
