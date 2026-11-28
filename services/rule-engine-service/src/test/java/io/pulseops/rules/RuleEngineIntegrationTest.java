package io.pulseops.rules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "pulseops.outbox.poll-interval-ms=200"
})
@AutoConfigureMockMvc
@Testcontainers
class RuleEngineIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void registerDynamicProps(DynamicPropertyRegistry registry) {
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

    @Test
    void cachesRulesInRedisEvictsOnUpdateAndPublishesMatchedAlertsOnly() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "checkout-critical",
                                  "rank": 1,
                                  "scope": "default",
                                  "source_pattern": "prometheus",
                                  "severity_pattern": "CRITICAL",
                                  "label_conditions": {"service": "checkout"},
                                  "priority_mapping": "P1",
                                  "dedup_window_seconds": 300
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        String ruleId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asText();

        // Reject rank tie in same scope
        mockMvc.perform(post("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "rank-tie", "rank": 1, "scope": "default", "priority_mapping": "P2"}
                                """))
                .andExpect(status().isConflict());

        // Populate Redis rule-list cache on GET and confirm eviction on PUT
        mockMvc.perform(get("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("checkout-critical"));

        assertThat(redisTemplate.hasKey("rule-list:all")).isTrue();

        mockMvc.perform(put("/api/v1/rules/" + ruleId)
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "checkout-critical",
                                  "rank": 1,
                                  "scope": "default",
                                  "source_pattern": "prometheus",
                                  "severity_pattern": "CRITICAL",
                                  "label_conditions": {"service": "checkout"},
                                  "priority_mapping": "P2",
                                  "dedup_window_seconds": 300
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority_mapping").value("P2"));

        assertThat(redisTemplate.hasKey("rule-list:all")).isFalse();

        // Send unmatched alert + matched alert to alert.raw and verify only matched emits to alert.evaluated
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ));
             KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                     ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                     ConsumerConfig.GROUP_ID_CONFIG, "rule-test-verifier",
                     ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                     ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                     ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
             ))) {
            consumer.subscribe(List.of(KafkaTopics.ALERT_EVALUATED));

            AlertReceivedEvent noise = new AlertReceivedEvent(
                    UUID.randomUUID(), "evt-noise-1", Instant.now(), Instant.now(),
                    "datadog", "MinorSpike", AlertSeverity.INFO, "fp-noise", Map.of("service", "billing"), Map.of());
            AlertReceivedEvent match = new AlertReceivedEvent(
                    UUID.randomUUID(), "evt-match-1", Instant.now(), Instant.now(),
                    "prometheus", "CheckoutDown", AlertSeverity.CRITICAL, "fp-match", Map.of("service", "checkout"), Map.of());

            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_RAW, "fp-noise",
                    objectMapper.writeValueAsString(EventEnvelope.of("evt-noise-1", AlertReceivedEvent.EVENT_TYPE,
                            Instant.now(), Instant.now(), UUID.randomUUID().toString(), noise)))).get();

            String matchedEnvelope = objectMapper.writeValueAsString(EventEnvelope.of("evt-match-1",
                    AlertReceivedEvent.EVENT_TYPE, Instant.now(), Instant.now(), UUID.randomUUID().toString(), match));
            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_RAW, "fp-match", matchedEnvelope)).get();
            producer.send(new ProducerRecord<>(KafkaTopics.ALERT_RAW, "fp-match", matchedEnvelope)).get();

            java.util.List<ConsumerRecord<String, String>> collected = new java.util.ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(500));
                batch.forEach(collected::add);
                assertThat(collected).hasSize(1);
            });
            // Ensure no second record slips in from noise or duplicate delivery
            ConsumerRecords<String, String> trailing = consumer.poll(Duration.ofMillis(700));
            trailing.forEach(collected::add);
            assertThat(collected).hasSize(1);

            JsonNode out = objectMapper.readTree(collected.get(0).value());
            assertThat(out.get("event_type").asText()).isEqualTo("AlertEvaluatedEvent");
            assertThat(out.get("payload").get("assigned_priority").asText()).isEqualTo("P2");
            assertThat(out.get("payload").get("matched_rule_name").asText()).isEqualTo("checkout-critical");
        }
    }
}
