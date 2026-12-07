package io.pulseops.gateway.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.common.api.ApiErrorResponse;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.gateway.api.GatewayFallbackController;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    private final List<String> allowedOrigins;
    private final ObjectMapper objectMapper;
    private final String apiKeyVerifyUrl;

    public GatewaySecurityConfig(
            @Value("${pulseops.cors.allowed-origins:http://localhost:3000,http://localhost:8080}") String allowedOriginsCsv,
            @Value("${pulseops.gateway.api-key-verify-url:http://alert-ingestion-service/internal/v1/api-keys/verify}") String apiKeyVerifyUrl,
            ObjectMapper objectMapper) {
        this.allowedOrigins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        this.apiKeyVerifyUrl = apiKeyVerifyUrl;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityWebFilterChain gatewaySecurityWebFilterChain(
            ServerHttpSecurity http,
            KeycloakReactiveJwtConverter jwtConverter,
            WebClient.Builder loadBalancedWebClientBuilder,
            ObjectProvider<ReactiveCircuitBreakerFactory<?, ?>> circuitBreakerFactoryProvider) {
        ApiKeyWebFilter apiKeyWebFilter = new ApiKeyWebFilter(
                loadBalancedWebClientBuilder,
                apiKeyVerifyUrl,
                circuitBreakerFactoryProvider.getIfAvailable(),
                objectMapper
        );
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                        .pathMatchers("/internal/**").denyAll()
                        .pathMatchers("/api/v1/**", "/webhooks/v1/**", "/fallback/**").authenticated()
                        .anyExchange().denyAll()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler(accessDeniedHandler())
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter))
                )
                .addFilterBefore(apiKeyWebFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of(
                HttpMethod.GET.name(),
                HttpMethod.POST.name(),
                HttpMethod.PATCH.name(),
                HttpMethod.PUT.name(),
                HttpMethod.DELETE.name(),
                HttpMethod.OPTIONS.name()
        ));
        configuration.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                GatewaySecurityHeaders.HEADER_API_KEY
        ));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private ServerAuthenticationEntryPoint authenticationEntryPoint() {
        return (exchange, ex) -> writeError(
                exchange.getResponse(),
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED",
                "Authentication required",
                exchange.getRequest().getPath().value()
        );
    }

    private ServerAccessDeniedHandler accessDeniedHandler() {
        return (exchange, denied) -> writeError(
                exchange.getResponse(),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Insufficient permissions",
                exchange.getRequest().getPath().value()
        );
    }

    private Mono<Void> writeError(
            org.springframework.http.server.reactive.ServerHttpResponse response,
            HttpStatus status,
            String code,
            String message,
            String path) {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        ApiErrorResponse payload = GatewayFallbackController.buildError(status, code, message, path);
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(payload);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException ex) {
            return response.setComplete();
        }
    }
}
