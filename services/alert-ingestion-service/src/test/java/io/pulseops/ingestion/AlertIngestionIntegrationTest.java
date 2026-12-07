package io.pulseops.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.security.GatewaySecurityHeaders;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "pulseops.outbox.poll-interval-ms=200",
        "pulseops.outbox.kafka-timeout-ms=1000",
        "pulseops.outbox.send-timeout-ms=1500"
})
@AutoConfigureMockMvc
@AutoConfigureObservability
@Testcontainers
class AlertIngestionIntegrationTest {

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
    private JdbcTemplate jdbcTemplate;

    @Test
    void managesApiKeysCachesInRedisAndBuffersOutboxAcrossKafkaOutage() throws Exception {
        mockMvc.perform(post("/api/v1/api-keys")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"denied\"}"))
                .andExpect(status().isForbidden());

        MvcResult keyResult = mockMvc.perform(post("/api/v1/api-keys")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"prometheus-ingest\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode keyJson = objectMapper.readTree(keyResult.getResponse().getContentAsString());
        String keyId = keyJson.get("id").asText();
        String rawKey = keyJson.get("raw_key").asText();

        mockMvc.perform(post("/internal/v1/api-keys/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("api_key", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.roles").value("SERVICE_ACCOUNT"));

        assertThat(redisTemplate.keys("apikey:*")).hasSize(1);

        MvcResult ingestResult = mockMvc.perform(post("/api/v1/alerts")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "api-key:prometheus-ingest")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "SERVICE_ACCOUNT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "event_id", "evt-kafka-001",
                                "occurred_at", "2026-11-27T13:00:00Z",
                                "source", "prometheus",
                                "alert_name", "DiskFull",
                                "severity", "CRITICAL",
                                "labels", Map.of("host", "db-01"),
                                "payload", Map.of("disk_usage", 98)
                        ))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.priority").value("P1"))
                .andReturn();

        String expectedFingerprint = objectMapper.readTree(ingestResult.getResponse().getContentAsString())
                .get("alert_fingerprint").asText();

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-verifier",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
        ))) {
            consumer.subscribe(List.of(KafkaTopics.ALERT_RAW));

            List<ConsumerRecord<String, String>> delivered = new ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(300));
                batch.forEach(delivered::add);
                assertThat(delivered).hasSize(1);
            });

            ConsumerRecord<String, String> record = delivered.get(0);
            assertThat(record.key()).isEqualTo(expectedFingerprint);

            Header traceparentHeader = record.headers().lastHeader("traceparent");
            assertThat(traceparentHeader).isNotNull();
            String traceparent = new String(traceparentHeader.value(), StandardCharsets.UTF_8);
            assertThat(traceparent).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[01]");

            JsonNode envelope = objectMapper.readTree(record.value());
            assertThat(envelope.get("schema_version").asText()).isEqualTo("1.0");
            assertThat(envelope.get("event_type").asText()).isEqualTo("AlertReceivedEvent");
            assertThat(traceparent.substring(3, 35)).isEqualTo(envelope.get("trace_id").asText());
            assertThat(envelope.get("payload").get("event_id").asText()).isEqualTo("evt-kafka-001");
            assertThat(envelope.get("payload").get("alert_name").asText()).isEqualTo("DiskFull");

            MvcResult promResult = mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(promResult.getResponse().getContentAsString())
                    .contains("pulseops_alerts_ingested_total")
                    .contains("application=\"alert-ingestion-service\"")
                    .contains("source=\"prometheus\"")
                    .contains("severity=\"CRITICAL\"");

            // Pause Kafka broker to simulate outage, post 5 alerts, then unpause and verify all 5 deliver
            boolean paused = false;
            try {
                kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
                paused = true;

                for (int i = 1; i <= 5; i++) {
                    mockMvc.perform(post("/api/v1/alerts")
                                    .header(GatewaySecurityHeaders.HEADER_USER_ID, "api-key:prometheus-ingest")
                                    .header(GatewaySecurityHeaders.HEADER_ROLES, "SERVICE_ACCOUNT")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(Map.of(
                                            "event_id", "evt-outage-" + i,
                                            "occurred_at", "2026-11-28T14:00:0" + i + "Z",
                                            "source", "prometheus",
                                            "alert_name", "OutageBuffered" + i,
                                            "severity", "HIGH",
                                            "labels", Map.of("host", "app-" + i)
                                    ))))
                            .andExpect(status().isAccepted());
                }

                Integer pendingDuringOutage = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM outbox_events WHERE status = 'PENDING'", Integer.class);
                assertThat(pendingDuringOutage).isEqualTo(5);
            } finally {
                if (paused) {
                    kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec();
                }
            }

            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                Integer remainingPending = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM outbox_events WHERE status = 'PENDING'", Integer.class);
                assertThat(remainingPending).isZero();
            });

            List<ConsumerRecord<String, String>> outageRecovered = new ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(400));
                batch.forEach(outageRecovered::add);
                assertThat(outageRecovered).hasSize(5);
            });
        }

        mockMvc.perform(delete("/api/v1/api-keys/" + keyId)
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN"))
                .andExpect(status().isNoContent());

        assertThat(redisTemplate.keys("apikey:*")).isEmpty();

        mockMvc.perform(post("/internal/v1/api-keys/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("api_key", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));
    }
}
