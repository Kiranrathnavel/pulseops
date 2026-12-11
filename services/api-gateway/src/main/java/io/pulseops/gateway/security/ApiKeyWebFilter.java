package io.pulseops.gateway.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.api.ApiErrorResponse;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.gateway.api.GatewayFallbackController;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.lang.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Validates X-PulseOps-Api-Key headers against Alert Ingestion Service when no Bearer token is provided.
 * Uses a Resilience4j circuit breaker so downstream outages return 503 instead of false 401 responses.
 */
public class ApiKeyWebFilter implements WebFilter {

    private final WebClient webClient;
    private final String verifyUrl;
    @Nullable
    private final ReactiveCircuitBreaker circuitBreaker;
    @Nullable
    private final ObjectMapper objectMapper;

    public ApiKeyWebFilter(WebClient.Builder loadBalancedWebClientBuilder, String verifyUrl) {
        this(loadBalancedWebClientBuilder, verifyUrl, null, null);
    }

    public ApiKeyWebFilter(
            WebClient.Builder loadBalancedWebClientBuilder,
            String verifyUrl,
            @Nullable ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory,
            @Nullable ObjectMapper objectMapper) {
        boolean usesExplicitPort = hasExplicitPort(verifyUrl);
        this.webClient = usesExplicitPort
                ? WebClient.builder().build()
                : loadBalancedWebClientBuilder.build();
        this.verifyUrl = verifyUrl;
        this.circuitBreaker = circuitBreakerFactory != null ? circuitBreakerFactory.create("apiKeyVerifyCb") : null;
        this.objectMapper = objectMapper;
    }

    private static boolean hasExplicitPort(String url) {
        try {
            return URI.create(url).getPort() > 0;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String apiKey = exchange.getRequest().getHeaders().getFirst(GatewaySecurityHeaders.HEADER_API_KEY);
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        if (apiKey == null || apiKey.isBlank() || (authorization != null && !authorization.isBlank())) {
            return chain.filter(exchange);
        }

        Mono<ApiKeyVerifyResult> call = webClient.post()
                .uri(verifyUrl)
                .bodyValue(Map.of("api_key", apiKey.trim()))
                .retrieve()
                .bodyToMono(ApiKeyVerifyResult.class)
                .onErrorResume(
                        ex -> ex instanceof WebClientResponseException wce && wce.getStatusCode().is4xxClientError(),
                        ex -> Mono.just(ApiKeyVerifyResult.invalid())
                )
                .defaultIfEmpty(ApiKeyVerifyResult.invalid());

        Mono<ApiKeyVerifyResult> protectedCall = circuitBreaker != null
                ? circuitBreaker.run(call, throwable -> Mono.just(ApiKeyVerifyResult.unavailable()))
                : call.onErrorReturn(ApiKeyVerifyResult.unavailable());

        return protectedCall.flatMap(result -> {
            if (result.serviceUnavailable()) {
                return writeUnavailable(exchange);
            }
            if (!result.valid() || result.principal() == null || result.roles() == null) {
                return chain.filter(exchange);
            }
            List<SimpleGrantedAuthority> authorities = Arrays.stream(result.roles().split(","))
                    .map(String::trim)
                    .filter(r -> !r.isEmpty())
                    .map(r -> r.startsWith(GatewaySecurityHeaders.ROLE_PREFIX)
                            ? r
                            : GatewaySecurityHeaders.ROLE_PREFIX + r)
                    .map(SimpleGrantedAuthority::new)
                    .toList();
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(result.principal(), null, authorities);
            return chain.filter(exchange)
                    .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication));
        });
    }

    private Mono<Void> writeUnavailable(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set("X-PulseOps-Fallback", "true");
        if (objectMapper == null) {
            return response.setComplete();
        }
        ApiErrorResponse payload = GatewayFallbackController.buildError(
                HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_UNAVAILABLE",
                "API-key verification service is temporarily unavailable. Please retry shortly.",
                exchange.getRequest().getPath().value()
        );
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(payload);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException ex) {
            return response.setComplete();
        }
    }

    public record ApiKeyVerifyResult(boolean valid, String principal, String roles, boolean serviceUnavailable) {
        public ApiKeyVerifyResult(boolean valid, String principal, String roles) {
            this(valid, principal, roles, false);
        }

        static ApiKeyVerifyResult invalid() {
            return new ApiKeyVerifyResult(false, null, null, false);
        }

        static ApiKeyVerifyResult unavailable() {
            return new ApiKeyVerifyResult(false, null, null, true);
        }
    }
}
