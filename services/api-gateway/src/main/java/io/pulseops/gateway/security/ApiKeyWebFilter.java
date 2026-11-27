package io.pulseops.gateway.security;

import io.pulseops.common.security.GatewaySecurityHeaders;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Validates X-PulseOps-Api-Key headers against Alert Ingestion Service when no Bearer token is provided.
 * Registered explicitly inside GatewaySecurityConfig (not as a global WebFilter bean) to avoid double invocation.
 */
public class ApiKeyWebFilter implements WebFilter {

    private final WebClient webClient;
    private final String verifyUrl;

    public ApiKeyWebFilter(WebClient.Builder loadBalancedWebClientBuilder, String verifyUrl) {
        this.webClient = loadBalancedWebClientBuilder.build();
        this.verifyUrl = verifyUrl;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String apiKey = exchange.getRequest().getHeaders().getFirst(GatewaySecurityHeaders.HEADER_API_KEY);
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        if (apiKey == null || apiKey.isBlank() || (authorization != null && !authorization.isBlank())) {
            return chain.filter(exchange);
        }

        return webClient.post()
                .uri(verifyUrl)
                .bodyValue(Map.of("api_key", apiKey.trim()))
                .retrieve()
                .bodyToMono(ApiKeyVerifyResult.class)
                .onErrorReturn(ApiKeyVerifyResult.invalid())
                .defaultIfEmpty(ApiKeyVerifyResult.invalid())
                .flatMap(result -> {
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

    public record ApiKeyVerifyResult(boolean valid, String principal, String roles) {
        static ApiKeyVerifyResult invalid() {
            return new ApiKeyVerifyResult(false, null, null);
        }
    }
}
