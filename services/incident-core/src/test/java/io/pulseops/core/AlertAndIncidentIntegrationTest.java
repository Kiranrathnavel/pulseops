package io.pulseops.core;

import io.pulseops.core.api.dto.AlertDetailResponse;
import io.pulseops.core.api.dto.AlertIngestResponse;
import io.pulseops.core.api.dto.ApiErrorResponse;
import io.pulseops.core.api.dto.IncidentResponse;
import io.pulseops.core.domain.IncidentPriority;
import io.pulseops.core.domain.IncidentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class AlertAndIncidentIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void ingestsCanonicalAlertCreatesIncidentAndManagesLifecycle() {
        Map<String, Object> alertRequest = Map.of(
                "event_id", "evt-int-001",
                "occurred_at", "2026-11-27T12:00:00Z",
                "source", "prometheus",
                "alert_name", "DatabaseConnectionFailure",
                "severity", "CRITICAL",
                "labels", Map.of("service", "payments-api", "env", "prod"),
                "payload", Map.of("active_connections", 0, "error_rate", 0.99)
        );

        ResponseEntity<AlertIngestResponse> ingestResponse = restTemplate.postForEntity(
                "/api/v1/alerts",
                alertRequest,
                AlertIngestResponse.class
        );

        assertThat(ingestResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        AlertIngestResponse created = ingestResponse.getBody();
        assertThat(created).isNotNull();
        assertThat(created.eventId()).isEqualTo("evt-int-001");
        assertThat(created.alertFingerprint()).hasSize(64);
        assertThat(created.incidentStatus()).isEqualTo(IncidentStatus.FIRING);
        assertThat(created.priority()).isEqualTo(IncidentPriority.P1);

        ResponseEntity<AlertDetailResponse> alertDetail = restTemplate.getForEntity(
                "/api/v1/alerts/" + created.alertId(),
                AlertDetailResponse.class
        );
        assertThat(alertDetail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(alertDetail.getBody()).isNotNull();
        assertThat(alertDetail.getBody().rawEnvelope()).containsEntry("event_id", "evt-int-001");
        assertThat(alertDetail.getBody().payload()).containsEntry("error_rate", 0.99);

        // Duplicate event_id is rejected with 409 Conflict
        ResponseEntity<ApiErrorResponse> duplicateResponse = restTemplate.postForEntity(
                "/api/v1/alerts",
                alertRequest,
                ApiErrorResponse.class
        );
        assertThat(duplicateResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicateResponse.getBody()).isNotNull();
        assertThat(duplicateResponse.getBody().code()).isEqualTo("DUPLICATE_EVENT_ID");

        // List incidents filtered by status and priority
        ResponseEntity<String> filteredList = restTemplate.getForEntity(
                "/api/v1/incidents?status=FIRING&priority=P1",
                String.class
        );
        assertThat(filteredList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(filteredList.getBody()).contains(created.incidentId().toString());

        // Add timeline annotation independently
        ResponseEntity<String> noteResponse = restTemplate.postForEntity(
                "/api/v1/incidents/" + created.incidentId() + "/annotations",
                Map.of("actor", "arjun@pulseops.io", "note", "Paged DB SRE team"),
                String.class
        );
        assertThat(noteResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Acknowledge incident with an investigation note
        ResponseEntity<IncidentResponse> ackResponse = patchIncident(
                created.incidentId(),
                Map.of("status", "ACKNOWLEDGED", "actor", "rajan@pulseops.io", "note", "Checking primary RDS logs")
        );
        assertThat(ackResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ackResponse.getBody()).isNotNull();
        assertThat(ackResponse.getBody().status()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(ackResponse.getBody().acknowledgedBy()).isEqualTo("rajan@pulseops.io");
        assertThat(ackResponse.getBody().annotations()).hasSize(2);

        // Resolve then close incident
        ResponseEntity<IncidentResponse> resolvedResponse = patchIncident(
                created.incidentId(),
                Map.of("status", "RESOLVED", "actor", "priya@pulseops.io", "note", "Failover completed")
        );
        assertThat(resolvedResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resolvedResponse.getBody()).isNotNull();
        assertThat(resolvedResponse.getBody().status()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(resolvedResponse.getBody().resolvedBy()).isEqualTo("priya@pulseops.io");
        assertThat(resolvedResponse.getBody().annotations()).hasSize(3);

        ResponseEntity<IncidentResponse> closedResponse = patchIncident(
                created.incidentId(),
                Map.of("status", "CLOSED", "actor", "system")
        );
        assertThat(closedResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(closedResponse.getBody()).isNotNull();
        assertThat(closedResponse.getBody().status()).isEqualTo(IncidentStatus.CLOSED);

        // Invalid transition from CLOSED -> ACKNOWLEDGED returns 409 Conflict
        ResponseEntity<ApiErrorResponse> invalidTransition = patchIncidentError(
                created.incidentId(),
                Map.of("status", "ACKNOWLEDGED", "actor", "rajan@pulseops.io")
        );
        assertThat(invalidTransition.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(invalidTransition.getBody()).isNotNull();
        assertThat(invalidTransition.getBody().code()).isEqualTo("INVALID_STATE_TRANSITION");
    }

    @Test
    void returnsBadRequestForInvalidCanonicalEnvelopeAndNotFoundForMissingIncident() {
        ResponseEntity<ApiErrorResponse> badAlert = restTemplate.postForEntity(
                "/api/v1/alerts",
                Map.of("source", "prometheus"),
                ApiErrorResponse.class
        );
        assertThat(badAlert.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badAlert.getBody()).isNotNull();
        assertThat(badAlert.getBody().fieldErrors()).containsKeys("eventId", "occurredAt", "alertName", "severity");

        ResponseEntity<ApiErrorResponse> missingIncident = restTemplate.getForEntity(
                "/api/v1/incidents/" + UUID.randomUUID(),
                ApiErrorResponse.class
        );
        assertThat(missingIncident.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private ResponseEntity<IncidentResponse> patchIncident(UUID incidentId, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(
                "/api/v1/incidents/" + incidentId,
                HttpMethod.PATCH,
                new HttpEntity<>(body, headers),
                IncidentResponse.class
        );
    }

    private ResponseEntity<ApiErrorResponse> patchIncidentError(UUID incidentId, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(
                "/api/v1/incidents/" + incidentId,
                HttpMethod.PATCH,
                new HttpEntity<>(body, headers),
                ApiErrorResponse.class
        );
    }
}
