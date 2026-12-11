package io.pulseops.gateway;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false"
        }
)
@AutoConfigureWebTestClient
@AutoConfigureObservability
class ApiGatewaySecurityTest {

    private static HttpServer downstreamMock;
    private static int downstreamPort;
    private static final AtomicBoolean FAIL_API_KEY_VERIFY = new AtomicBoolean(false);
    private static final AtomicBoolean FAIL_AUDIT_ROUTE = new AtomicBoolean(false);

    static {
        try {
            downstreamMock = HttpServer.create(new InetSocketAddress(0), 0);
            downstreamPort = downstreamMock.getAddress().getPort();

            downstreamMock.createContext("/internal/v1/api-keys/verify", exchange -> {
                if (FAIL_API_KEY_VERIFY.get()) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
                byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
                String body = new String(bodyBytes, StandardCharsets.UTF_8);
                String responseJson = body.contains("valid-key")
                        ? "{\"valid\":true,\"principal\":\"api-key:prometheus\",\"roles\":\"SERVICE_ACCOUNT\"}"
                        : "{\"valid\":false,\"principal\":null,\"roles\":null}";
                byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });

            downstreamMock.createContext("/api/v1/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                if (FAIL_AUDIT_ROUTE.get() && path.startsWith("/api/v1/audit")) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
                String userId = exchange.getRequestHeaders().getFirst("X-User-Id");
                String roles = exchange.getRequestHeaders().getFirst("X-Roles");
                String json = String.format(
                        "{\"path\":\"%s\",\"user_id\":\"%s\",\"roles\":\"%s\"}",
                        path,
                        userId == null ? "" : userId,
                        roles == null ? "" : roles
                );
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });

            downstreamMock.start();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @AfterAll
    static void stopMockServer() {
        if (downstreamMock != null) {
            downstreamMock.stop(0);
        }
    }

    @DynamicPropertySource
    static void configureRoutes(DynamicPropertyRegistry registry) {
        String baseUri = "http://localhost:" + downstreamPort;
        registry.add("spring.cloud.discovery.client.simple.instances.alert-ingestion-service[0].uri", () -> baseUri);
        registry.add("spring.cloud.discovery.client.simple.instances.rule-engine-service[0].uri", () -> baseUri);
        registry.add("spring.cloud.discovery.client.simple.instances.incident-lifecycle-service[0].uri", () -> baseUri);
        registry.add("spring.cloud.discovery.client.simple.instances.escalation-service[0].uri", () -> baseUri);
        registry.add("spring.cloud.discovery.client.simple.instances.notification-dispatch-service[0].uri", () -> baseUri);
        registry.add("spring.cloud.discovery.client.simple.instances.audit-service[0].uri", () -> baseUri);
    }

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @AfterEach
    void resetChaosFlagsAndBreakers() {
        FAIL_API_KEY_VERIFY.set(false);
        FAIL_AUDIT_ROUTE.set(false);
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    @Test
    void rejectsUnauthenticatedAndInternalPathsEvenWithSpoofedHeaders() {
        webTestClient.get().uri("/api/v1/incidents")
                .header("X-User-Id", "spoofed-admin")
                .header("X-Roles", "ADMIN")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.code").isEqualTo("UNAUTHORIZED");

        webTestClient.mutateWith(mockJwt()
                        .jwt(jwt -> jwt.claim("preferred_username", "admin@pulseops.io")
                                .claim("realm_access", Map.of("roles", List.of("ADMIN")))))
                .post().uri("/internal/v1/api-keys/verify")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void stripsSpoofedHeadersAndInjectsVerifiedJwtIdentity() {
        webTestClient.mutateWith(mockJwt()
                        .jwt(jwt -> jwt.subject("operator@pulseops.io"))
                        .authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
                .get().uri("/api/v1/incidents")
                .header("X-User-Id", "forged-user")
                .header("X-Roles", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/v1/incidents")
                .jsonPath("$.user_id").isEqualTo("operator@pulseops.io")
                .jsonPath("$.roles").isEqualTo("OPERATOR");

        for (String routePath : List.of(
                "/api/v1/rules",
                "/api/v1/escalation-policies",
                "/api/v1/notifications",
                "/api/v1/audit/events")) {
            webTestClient.mutateWith(mockJwt()
                            .jwt(jwt -> jwt.subject("viewer@pulseops.io"))
                            .authorities(new SimpleGrantedAuthority("ROLE_VIEWER")))
                    .get().uri(routePath)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.path").isEqualTo(routePath)
                    .jsonPath("$.roles").isEqualTo("VIEWER");
        }

        webTestClient.mutateWith(mockJwt()
                        .jwt(jwt -> jwt.subject("admin@pulseops.io"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .post().uri("/api/v1/replay")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"start_time\":\"2026-12-01T10:00:00Z\",\"end_time\":\"2026-12-01T11:00:00Z\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/v1/replay")
                .jsonPath("$.user_id").isEqualTo("admin@pulseops.io")
                .jsonPath("$.roles").isEqualTo("ADMIN");
    }

    @Test
    void validatesApiKeyAndRewritesWebhookPath() {
        webTestClient.post().uri("/webhooks/v1/alerts")
                .header("X-PulseOps-Api-Key", "pk_test.valid-key")
                .header("X-User-Id", "forged")
                .header("X-Roles", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/v1/alerts")
                .jsonPath("$.user_id").isEqualTo("api-key:prometheus")
                .jsonPath("$.roles").isEqualTo("SERVICE_ACCOUNT");

        webTestClient.post().uri("/api/v1/alerts")
                .header("X-PulseOps-Api-Key", "pk_test.bad-key")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void exposesPrometheusEndpointAndBlocksSensitiveActuatorPaths() {
        webTestClient.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(body).contains("application=\"api-gateway\""));

        webTestClient.get().uri("/actuator/env")
                .exchange()
                .expectStatus().isUnauthorized();

        webTestClient.mutateWith(mockJwt()
                        .jwt(jwt -> jwt.claim("preferred_username", "admin@pulseops.io")
                                .claim("realm_access", Map.of("roles", List.of("ADMIN")))))
                .get().uri("/actuator/env")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void opensPerServiceCircuitBreakerReturns503FallbackAndIsolatesOtherRoutes() {
        FAIL_AUDIT_ROUTE.set(true);

        for (int i = 0; i < 6; i++) {
            webTestClient.mutateWith(mockJwt()
                            .jwt(jwt -> jwt.subject("viewer@pulseops.io"))
                            .authorities(new SimpleGrantedAuthority("ROLE_VIEWER")))
                    .get().uri("/api/v1/audit/events")
                    .exchange()
                    .expectStatus().isEqualTo(503)
                    .expectHeader().valueEquals("X-PulseOps-Fallback", "true")
                    .expectBody()
                    .jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
        }

        assertThat(circuitBreakerRegistry.circuitBreaker("auditServiceCb").getState())
                .isEqualTo(CircuitBreaker.State.OPEN);

        // Verify healthy downstream route continues serving 200 OK
        webTestClient.mutateWith(mockJwt()
                        .jwt(jwt -> jwt.subject("operator@pulseops.io"))
                        .authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
                .get().uri("/api/v1/incidents")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/v1/incidents");
        assertThat(circuitBreakerRegistry.circuitBreaker("incidentLifecycleCb").getState())
                .isEqualTo(CircuitBreaker.State.CLOSED);

        webTestClient.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(body)
                        .contains("resilience4j_circuitbreaker_state")
                        .contains("resilience4j_circuitbreaker_calls_seconds_count"));
    }

    @Test
    void returns503JsonInsteadOfFalse401WhenApiKeyVerificationIsUnavailable() {
        FAIL_API_KEY_VERIFY.set(true);

        webTestClient.post().uri("/webhooks/v1/alerts")
                .header("X-PulseOps-Api-Key", "pk_test.valid-key")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals("X-PulseOps-Fallback", "true")
                .expectBody()
                .jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
    }
}
