package io.pulseops.core;

import io.pulseops.core.api.dto.AlertIngestResponse;
import io.pulseops.core.api.dto.ApiErrorResponse;
import io.pulseops.core.api.dto.CreateApiKeyResponse;
import io.pulseops.core.api.dto.IncidentResponse;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class KeycloakSecurityIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Container
    static GenericContainer<?> keycloak = new GenericContainer<>("quay.io/keycloak/keycloak:24.0.5")
            .withExposedPorts(8080)
            .withEnv("KEYCLOAK_ADMIN", "admin")
            .withEnv("KEYCLOAK_ADMIN_PASSWORD", "admin")
            .withEnv("KC_HEALTH_ENABLED", "true")
            .withCopyFileToContainer(
                    MountableFile.forClasspathResource("keycloak/pulseops-realm.json"),
                    "/opt/keycloak/data/import/pulseops-realm.json"
            )
            .withCommand("start-dev", "--import-realm")
            .waitingFor(Wait.forHttp("/health/ready")
                    .forPort(8080)
                    .forStatusCode(200)
                    .withStartupTimeout(Duration.ofMinutes(2)));

    @DynamicPropertySource
    static void registerKeycloakProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> keycloakBaseUrl() + "/realms/pulseops/protocol/openid-connect/certs");
    }

    private static String keycloakBaseUrl() {
        return "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(8080);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void enforcesRealKeycloakJwtAndServiceAccountApiKeyEndToEnd() {
        // 1. Unauthenticated request returns 401
        ResponseEntity<ApiErrorResponse> unauth = restTemplate.getForEntity("/api/v1/incidents", ApiErrorResponse.class);
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        String adminToken = fetchAccessToken("admin@pulseops.io", "admin123");
        String operatorToken = fetchAccessToken("operator@pulseops.io", "operator123");
        String viewerToken = fetchAccessToken("viewer@pulseops.io", "viewer123");

        // 2. Operator cannot access admin API-key creation endpoint (403)
        ResponseEntity<ApiErrorResponse> operatorDenied = restTemplate.exchange(
                "/api/v1/api-keys",
                HttpMethod.POST,
                bearerJsonEntity(operatorToken, Map.of("name", "prometheus-forbidden")),
                ApiErrorResponse.class
        );
        assertThat(operatorDenied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 3. Admin issues a scoped SERVICE_ACCOUNT API key
        ResponseEntity<CreateApiKeyResponse> apiKeyResp = restTemplate.exchange(
                "/api/v1/api-keys",
                HttpMethod.POST,
                bearerJsonEntity(adminToken, Map.of("name", "prometheus-kc-test")),
                CreateApiKeyResponse.class
        );
        assertThat(apiKeyResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(apiKeyResp.getBody()).isNotNull();
        String rawApiKey = apiKeyResp.getBody().rawKey();

        // 4. Producer ingests alert with X-PulseOps-Api-Key
        HttpHeaders apiKeyHeaders = new HttpHeaders();
        apiKeyHeaders.setContentType(MediaType.APPLICATION_JSON);
        apiKeyHeaders.set("X-PulseOps-Api-Key", rawApiKey);
        ResponseEntity<AlertIngestResponse> alertResp = restTemplate.postForEntity(
                "/api/v1/alerts",
                new HttpEntity<>(Map.of(
                        "event_id", "evt-kc-001",
                        "occurred_at", "2026-11-27T12:30:00Z",
                        "source", "prometheus",
                        "alert_name", "PodCrashLoop",
                        "severity", "HIGH",
                        "labels", Map.of("service", "orders-api")
                ), apiKeyHeaders),
                AlertIngestResponse.class
        );
        assertThat(alertResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(alertResp.getBody()).isNotNull();
        String incidentId = alertResp.getBody().incidentId().toString();

        // 5. Viewer can read but cannot acknowledge (403)
        ResponseEntity<IncidentResponse> viewerGet = restTemplate.exchange(
                "/api/v1/incidents/" + incidentId,
                HttpMethod.GET,
                bearerEntity(viewerToken),
                IncidentResponse.class
        );
        assertThat(viewerGet.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<ApiErrorResponse> viewerPatch = restTemplate.exchange(
                "/api/v1/incidents/" + incidentId,
                HttpMethod.PATCH,
                bearerJsonEntity(viewerToken, Map.of("status", "ACKNOWLEDGED")),
                ApiErrorResponse.class
        );
        assertThat(viewerPatch.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 6. Operator acknowledges incident and actor comes from JWT preferred_username
        ResponseEntity<IncidentResponse> operatorAck = restTemplate.exchange(
                "/api/v1/incidents/" + incidentId,
                HttpMethod.PATCH,
                bearerJsonEntity(operatorToken, Map.of("status", "ACKNOWLEDGED", "note", "Investigating pod logs")),
                IncidentResponse.class
        );
        assertThat(operatorAck.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(operatorAck.getBody()).isNotNull();
        assertThat(operatorAck.getBody().status()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(operatorAck.getBody().acknowledgedBy()).isEqualTo("operator@pulseops.io");

        // 7. Admin revokes key -> subsequent ingestion returns 401
        restTemplate.exchange(
                "/api/v1/api-keys/" + apiKeyResp.getBody().id(),
                HttpMethod.DELETE,
                bearerEntity(adminToken),
                Void.class
        );
        ResponseEntity<ApiErrorResponse> revokedPost = restTemplate.postForEntity(
                "/api/v1/alerts",
                new HttpEntity<>(Map.of(
                        "event_id", "evt-kc-002",
                        "occurred_at", "2026-11-27T12:31:00Z",
                        "source", "prometheus",
                        "alert_name", "PodCrashLoop",
                        "severity", "HIGH"
                ), apiKeyHeaders),
                ApiErrorResponse.class
        );
        assertThat(revokedPost.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private String fetchAccessToken(String username, String password) {
        String tokenUrl = keycloakBaseUrl() + "/realms/pulseops/protocol/openid-connect/token";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", "pulseops-api");
        form.add("client_secret", "pulseops-dev-secret");
        form.add("username", username);
        form.add("password", password);

        ResponseEntity<Map> response = restTemplate.postForEntity(tokenUrl, new HttpEntity<>(form, headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody().get("access_token").toString();
    }

    private HttpEntity<Void> bearerEntity(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(headers);
    }

    private HttpEntity<Object> bearerJsonEntity(String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }
}
