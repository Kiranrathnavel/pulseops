package io.pulseops.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.domain.IncidentStatus;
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
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "pulseops.outbox.poll-interval-ms=200",
        "pulseops.notification.retry.initial-interval-ms=20",
        "pulseops.notification.retry.multiplier=1.5",
        "pulseops.notification.retry.max-interval-ms=50"
})
@AutoConfigureMockMvc
@AutoConfigureObservability
@Testcontainers
class NotificationDispatchIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    @Container
    static GenericContainer<?> mailhog = new GenericContainer<>("mailhog/mailhog:v1.0.1")
            .withExposedPorts(1025, 8025);

    @DynamicPropertySource
    static void registerDynamicProps(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.mail.host", mailhog::getHost);
        registry.add("spring.mail.port", () -> mailhog.getMappedPort(1025));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    void deliversEmailToMailHogAndRoutesExhaustedFailuresToDlq() throws Exception {
        UUID incidentId = UUID.randomUUID();
        String eventId = "notif-evt-1";
        IncidentCreatedEvent createdEvent = new IncidentCreatedEvent(
                incidentId, "alert-1", "fp-1", "[prometheus] CheckoutDown",
                "prometheus", "CheckoutDown", IncidentPriority.P1, IncidentStatus.FIRING,
                null, Instant.now(), Instant.now()
        );

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName(),
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName()
        ));
             KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                     ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                     ConsumerConfig.GROUP_ID_CONFIG, "notif-test-verifier",
                     ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                     ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                     ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
             ))) {
            consumer.subscribe(List.of(KafkaTopics.NOTIFICATION_DISPATCHED, KafkaTopics.NOTIFICATION_FAILED_DLQ));

            String envelopeJson = objectMapper.writeValueAsString(EventEnvelope.of(
                    eventId, IncidentCreatedEvent.EVENT_TYPE, Instant.now(), Instant.now(),
                    UUID.randomUUID().toString(), createdEvent));
            // Deliver twice to verify PostgreSQL (source_event_id, recipient, channel) idempotency
            producer.send(new ProducerRecord<>(KafkaTopics.INCIDENT_CREATED, incidentId.toString(), envelopeJson)).get();
            producer.send(new ProducerRecord<>(KafkaTopics.INCIDENT_CREATED, incidentId.toString(), envelopeJson)).get();

            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                MvcResult res = mockMvc.perform(get("/api/v1/notifications?incident_id=" + incidentId)
                                .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                                .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                        .andExpect(status().isOk())
                        .andReturn();
                JsonNode page = objectMapper.readTree(res.getResponse().getContentAsString());
                assertThat(page.get("content").size()).isEqualTo(1);
                assertThat(page.get("content").get(0).get("status").asText()).isEqualTo("SENT");
            });

            // Verify email arrived inside MailHog REST API
            String mailhogApiUrl = "http://" + mailhog.getHost() + ":" + mailhog.getMappedPort(8025) + "/api/v2/messages";
            RestClient restClient = RestClient.create();
            String mailhogJson = restClient.get().uri(mailhogApiUrl).retrieve().body(String.class);
            JsonNode messages = objectMapper.readTree(mailhogJson);
            assertThat(messages.get("total").asInt()).isEqualTo(1);

            // Trigger unreachable Slack webhook via EscalationTriggeredEvent -> verify 3 retries & DLQ
            EscalationTriggeredEvent dlqEscalation = new EscalationTriggeredEvent(
                    UUID.randomUUID(), incidentId, "[prometheus] CheckoutDown",
                    IncidentPriority.P1, 2, IncidentStatus.ESCALATED, UUID.randomUUID(),
                    UUID.randomUUID(), "oncall2@pulseops.local", "http://127.0.0.1:1/unreachable-slack",
                    Instant.now()
            );
            producer.send(new ProducerRecord<>(KafkaTopics.ESCALATION_TRIGGERED, incidentId.toString(),
                    objectMapper.writeValueAsString(EventEnvelope.of(
                            "esc-dlq-1", EscalationTriggeredEvent.EVENT_TYPE, Instant.now(),
                            Instant.now(), UUID.randomUUID().toString(), dlqEscalation)))).get();

            List<ConsumerRecord<String, String>> events = new ArrayList<>();
            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(500));
                batch.forEach(events::add);
                assertThat(events.stream().anyMatch(r -> r.topic().equals(KafkaTopics.NOTIFICATION_DISPATCHED))).isTrue();
                assertThat(events.stream().anyMatch(r -> r.topic().equals(KafkaTopics.NOTIFICATION_FAILED_DLQ))).isTrue();
            });

            mockMvc.perform(get("/api/v1/notifications?status=FAILED_DLQ")
                            .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                            .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].attempts").value(3))
                    .andExpect(jsonPath("$.content[0].channel").value("SLACK"))
                    .andExpect(jsonPath("$.content[0].attempt_history.length()").value(3));

            // Stop MailHog SMTP server -> verify emailDispatch trips OPEN while Slack webhook keeps succeeding
            AtomicInteger slackCalls = new AtomicInteger(0);
            HttpServer slackMock = HttpServer.create(new InetSocketAddress(0), 0);
            slackMock.createContext("/slack-hook", exchange -> {
                slackCalls.incrementAndGet();
                byte[] ok = "ok".getBytes();
                exchange.sendResponseHeaders(200, ok.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(ok);
                }
            });
            slackMock.start();
            try {
                circuitBreakerRegistry.circuitBreaker("slackDispatch").reset();
                mailhog.getDockerClient().stopContainerCmd(mailhog.getContainerId()).exec();

                String slackWebhookUrl = "http://127.0.0.1:" + slackMock.getAddress().getPort() + "/slack-hook";
                for (int i = 1; i <= 2; i++) {
                    EscalationTriggeredEvent smtpDownIsolation = new EscalationTriggeredEvent(
                            UUID.randomUUID(), incidentId, "[prometheus] CheckoutDown",
                            IncidentPriority.P1, 2, IncidentStatus.ESCALATED, UUID.randomUUID(),
                            UUID.randomUUID(), "oncall-smtp-down@pulseops.local", slackWebhookUrl,
                            Instant.now()
                    );
                    producer.send(new ProducerRecord<>(KafkaTopics.ESCALATION_TRIGGERED, incidentId.toString(),
                            objectMapper.writeValueAsString(EventEnvelope.of(
                                    "esc-iso-" + i, EscalationTriggeredEvent.EVENT_TYPE, Instant.now(),
                                    Instant.now(), UUID.randomUUID().toString(), smtpDownIsolation)))).get();
                }

                Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                    assertThat(circuitBreakerRegistry.circuitBreaker("emailDispatch").getState())
                            .isEqualTo(CircuitBreaker.State.OPEN);
                    assertThat(circuitBreakerRegistry.circuitBreaker("slackDispatch").getState())
                            .isEqualTo(CircuitBreaker.State.CLOSED);
                    assertThat(slackCalls.get()).isEqualTo(2);
                });

                MvcResult promRes = mockMvc.perform(get("/actuator/prometheus"))
                        .andExpect(status().isOk())
                        .andReturn();
                assertThat(promRes.getResponse().getContentAsString())
                        .contains("resilience4j_circuitbreaker_state")
                        .contains("resilience4j_bulkhead_available_concurrent_calls");
            } finally {
                slackMock.stop(0);
            }
        }
    }
}
