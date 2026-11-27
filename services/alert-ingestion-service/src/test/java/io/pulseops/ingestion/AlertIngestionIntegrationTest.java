package io.pulseops.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.pulseops.common.security.GatewaySecurityHeaders;
import org.junit.jupiter.api.AfterAll;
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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"eureka.client.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class AlertIngestionIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    private static HttpServer lifecycleMock;
    private static int lifecyclePort;
    private static final UUID MOCK_INCIDENT_ID = UUID.randomUUID();

    static {
        try {
            lifecycleMock = HttpServer.create(new InetSocketAddress(0), 0);
            lifecyclePort = lifecycleMock.getAddress().getPort();
            lifecycleMock.createContext("/internal/v1/incidents", exchange -> {
                String json = String.format(
                        "{\"incident_id\":\"%s\",\"incident_status\":\"FIRING\",\"priority\":\"P1\"}",
                        MOCK_INCIDENT_ID
                );
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(201, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            lifecycleMock.start();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @AfterAll
    static void stopMock() {
        if (lifecycleMock != null) {
            lifecycleMock.stop(0);
        }
    }

    @DynamicPropertySource
    static void configureDiscovery(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.incident-lifecycle-service[0].uri",
                () -> "http://localhost:" + lifecyclePort);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void managesApiKeysAndIngestsAlertsAcrossServiceBoundary() throws Exception {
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

        mockMvc.perform(post("/api/v1/alerts")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "api-key:prometheus-ingest")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "SERVICE_ACCOUNT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "event_id", "evt-split-001",
                                "occurred_at", "2026-11-27T13:00:00Z",
                                "source", "prometheus",
                                "alert_name", "DiskFull",
                                "severity", "CRITICAL",
                                "labels", Map.of("host", "db-01")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.incident_id").value(MOCK_INCIDENT_ID.toString()))
                .andExpect(jsonPath("$.priority").value("P1"));

        mockMvc.perform(delete("/api/v1/api-keys/" + keyId)
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/internal/v1/api-keys/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("api_key", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));
    }
}
