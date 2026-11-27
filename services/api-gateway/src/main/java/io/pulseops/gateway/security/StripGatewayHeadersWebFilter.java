package io.pulseops.gateway.security;

import io.pulseops.common.security.GatewaySecurityHeaders;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Strips any client-supplied internal identity headers before security filters execute.
 */
@Component
public class StripGatewayHeadersWebFilter implements WebFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest sanitized = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(GatewaySecurityHeaders.HEADER_USER_ID);
                    headers.remove(GatewaySecurityHeaders.HEADER_ROLES);
                })
                .build();
        return chain.filter(exchange.mutate().request(sanitized).build());
    }
}
