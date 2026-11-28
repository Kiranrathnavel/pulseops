package io.pulseops.escalation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.escalation.domain.EscalationJobEntity;
import io.pulseops.escalation.domain.EscalationJobStatus;
import io.pulseops.escalation.repository.EscalationJobRepository;
import io.pulseops.escalation.service.EscalationJobService;
import io.pulseops.escalation.service.EscalationWorker;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "pulseops.escalation.scheduler-enabled=false",
        "pulseops.escalation.lease-seconds=30",
        "pulseops.outbox.poll-interval-ms=200"
})
@AutoConfigureMockMvc
@Testcontainers
class EscalationIntegrationTest {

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

    @Autowired
    private EscalationJobService jobService;

    @Autowired
    private EscalationWorker worker;

    @Autowired
    private EscalationJobRepository jobRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void claimsJobsWithSkipLockedRecoversExpiredLeasesAndCancelsOnAck() throws Exception {
        String tier2Id = createUser("oncall-t2", "t2@pulseops.local", "Tier 2 Engineer");
        String tier3Id = createUser("oncall-t3", "t3@pulseops.local", "Tier 3 Lead");

        MvcResult teamResult = mockMvc.perform(post("/api/v1/teams")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"core-sre\",\"description\":\"Core reliability team\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String teamId = objectMapper.readTree(teamResult.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/teams/" + teamId + "/members")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("user_id", tier2Id, "tier_order", 2))))
                .andExpect(status().isOk());

        MvcResult policyResult = mockMvc.perform(post("/api/v1/escalation-policies")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "default-p1-policy",
                                "team_id", teamId,
                                "tier1_wait_seconds", 1,
                                "tier2_wait_seconds", 60,
                                "tier2_user_id", tier2Id,
                                "tier3_user_id", tier3Id,
                                "is_default", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID policyId = UUID.fromString(objectMapper.readTree(policyResult.getResponse().getContentAsString()).get("id").asText());

        UUID incUnacked = UUID.randomUUID();
        UUID incAcked = UUID.randomUUID();

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ));
             KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                     ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                     ConsumerConfig.GROUP_ID_CONFIG, "esc-test-verifier",
                     ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                     ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                     ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
             ))) {
            consumer.subscribe(List.of(KafkaTopics.ESCALATION_TRIGGERED, KafkaTopics.ESCALATION_CANCELLED));

            sendIncidentCreated(producer, "evt-unacked", incUnacked, policyId);
            sendIncidentCreated(producer, "evt-acked", incAcked, policyId);

            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                assertThat(jobRepository.findByIncidentIdOrderByCreatedAtDesc(incUnacked)).hasSize(1);
                assertThat(jobRepository.findByIncidentIdOrderByCreatedAtDesc(incAcked)).hasSize(1);
            });

            // Cancel incAcked before due time expires
            IncidentStateChangedEvent ackEvent = new IncidentStateChangedEvent(
                    incAcked, "[prometheus] Latency", IncidentPriority.P1,
                    IncidentStatus.FIRING, IncidentStatus.ACKNOWLEDGED,
                    "operator@pulseops.io", Instant.now(), "Operator acked"
            );
            producer.send(new ProducerRecord<>(KafkaTopics.INCIDENT_STATE_CHANGED, incAcked.toString(),
                    objectMapper.writeValueAsString(EventEnvelope.of(
                            "evt-ack-state", IncidentStateChangedEvent.EVENT_TYPE, Instant.now(),
                            Instant.now(), UUID.randomUUID().toString(), ackEvent)))).get();

            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                EscalationJobEntity ackJob = jobRepository.findByIncidentIdOrderByCreatedAtDesc(incAcked).get(0);
                assertThat(ackJob.getStatus()).isEqualTo(EscalationJobStatus.CANCELLED);
            });

            // Wait for 1s window on incUnacked, simulate worker lease crash then recovery
            Thread.sleep(1200L);
            List<UUID> claimedByCrashed = jobService.claimDueJobs("worker-crashed", 10);
            assertThat(claimedByCrashed).hasSize(1);
            assertThat(jobService.claimDueJobs("worker-competing", 10)).isEmpty();

            // Simulate expired lease from crashed worker
            jdbcTemplate.update(
                    "UPDATE escalation_jobs SET lease_until = NOW() - INTERVAL '10 seconds' WHERE id = ?",
                    claimedByCrashed.get(0));

            worker.pollAndEscalate();

            List<ConsumerRecord<String, String>> events = new ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(500));
                batch.forEach(events::add);
                assertThat(events.stream().anyMatch(r -> r.topic().equals(KafkaTopics.ESCALATION_TRIGGERED))).isTrue();
                assertThat(events.stream().anyMatch(r -> r.topic().equals(KafkaTopics.ESCALATION_CANCELLED))).isTrue();
            });

            ConsumerRecord<String, String> triggeredRecord = events.stream()
                    .filter(r -> r.topic().equals(KafkaTopics.ESCALATION_TRIGGERED))
                    .findFirst()
                    .orElseThrow();
            JsonNode payload = objectMapper.readTree(triggeredRecord.value()).get("payload");
            assertThat(payload.get("incident_id").asText()).isEqualTo(incUnacked.toString());
            assertThat(payload.get("target_recipient_email").asText()).isEqualTo("t2@pulseops.local");
            assertThat(payload.get("target_status").asText()).isEqualTo("ESCALATED");

            mockMvc.perform(get("/api/v1/escalation-policies/jobs?incident_id=" + incUnacked)
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].tier").value(3));
        }
    }

    private String createUser(String username, String email, String displayName) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/users")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "display_name", displayName
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void sendIncidentCreated(
            KafkaProducer<String, String> producer,
            String eventId,
            UUID incidentId,
            UUID policyId) throws Exception {
        IncidentCreatedEvent event = new IncidentCreatedEvent(
                incidentId, eventId, "fp-" + incidentId, "[prometheus] Latency",
                "prometheus", "Latency", IncidentPriority.P1, IncidentStatus.FIRING,
                policyId, Instant.now(), Instant.now()
        );
        producer.send(new ProducerRecord<>(KafkaTopics.INCIDENT_CREATED, incidentId.toString(),
                objectMapper.writeValueAsString(EventEnvelope.of(
                        eventId, IncidentCreatedEvent.EVENT_TYPE, Instant.now(),
                        Instant.now(), UUID.randomUUID().toString(), event)))).get();
    }
}
