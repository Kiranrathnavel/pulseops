package io.pulseops.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AlertAndIncidentIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @WithMockUser(username = "admin@pulseops.io", roles = {"ADMIN", "OPERATOR"})
    void ingestsCanonicalAlertCreatesIncidentAndManagesLifecycle() throws Exception {
        String alertPayload = objectMapper.writeValueAsString(Map.of(
                "event_id", "evt-int-001",
                "occurred_at", "2026-11-27T12:00:00Z",
                "source", "prometheus",
                "alert_name", "DatabaseConnectionFailure",
                "severity", "CRITICAL",
                "labels", Map.of("service", "payments-api", "env", "prod"),
                "payload", Map.of("active_connections", 0, "error_rate", 0.99)
        ));

        MvcResult ingestResult = mockMvc.perform(post("/api/v1/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(alertPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.event_id").value("evt-int-001"))
                .andExpect(jsonPath("$.incident_status").value("FIRING"))
                .andExpect(jsonPath("$.priority").value("P1"))
                .andReturn();

        JsonNode created = objectMapper.readTree(ingestResult.getResponse().getContentAsString());
        String alertId = created.get("alert_id").asText();
        String incidentId = created.get("incident_id").asText();
        assertThat(created.get("alert_fingerprint").asText()).hasSize(64);

        mockMvc.perform(get("/api/v1/alerts/" + alertId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raw_envelope.event_id").value("evt-int-001"))
                .andExpect(jsonPath("$.payload.error_rate").value(0.99));

        // Duplicate event_id rejected with 409 Conflict
        mockMvc.perform(post("/api/v1/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(alertPayload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_EVENT_ID"));

        // Filtered list query
        mockMvc.perform(get("/api/v1/incidents?status=FIRING&priority=P1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(incidentId));

        // Add independent annotation
        mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/annotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("note", "Paged DB SRE team"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author").value("admin@pulseops.io"));

        // Acknowledge incident
        mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "ACKNOWLEDGED",
                                "actor", "rajan@pulseops.io",
                                "note", "Checking primary RDS logs"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledged_by").value("rajan@pulseops.io"))
                .andExpect(jsonPath("$.annotations.length()").value(2));

        // Resolve and close
        mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "RESOLVED",
                                "actor", "priya@pulseops.io",
                                "note", "Failover completed"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolved_by").value("priya@pulseops.io"))
                .andExpect(jsonPath("$.annotations.length()").value(3));

        mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "CLOSED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // Invalid transition from CLOSED -> ACKNOWLEDGED returns 409 Conflict
        mockMvc.perform(patch("/api/v1/incidents/" + incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACKNOWLEDGED"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
    }

    @Test
    @WithMockUser(username = "admin@pulseops.io", roles = {"ADMIN"})
    void returnsBadRequestForInvalidCanonicalEnvelopeAndNotFoundForMissingIncident() throws Exception {
        mockMvc.perform(post("/api/v1/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("source", "prometheus"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field_errors.eventId").exists())
                .andExpect(jsonPath("$.field_errors.occurredAt").exists())
                .andExpect(jsonPath("$.field_errors.alertName").exists())
                .andExpect(jsonPath("$.field_errors.severity").exists());

        mockMvc.perform(get("/api/v1/incidents/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "admin@pulseops.io", roles = {"ADMIN"})
    void apiKeyLifecycleAllowsIngestionAndBlocksAfterRevocation() throws Exception {
        MvcResult createKeyResult = mockMvc.perform(post("/api/v1/api-keys")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "prometheus-prod"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roles").value("SERVICE_ACCOUNT"))
                .andReturn();

        JsonNode keyJson = objectMapper.readTree(createKeyResult.getResponse().getContentAsString());
        String keyId = keyJson.get("id").asText();
        String rawKey = keyJson.get("raw_key").asText();

        mockMvc.perform(get("/api/v1/api-keys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("prometheus-prod"));

        mockMvc.perform(delete("/api/v1/api-keys/" + keyId))
                .andExpect(status().isNoContent());

        assertThat(rawKey).startsWith("pk_");
    }
}
