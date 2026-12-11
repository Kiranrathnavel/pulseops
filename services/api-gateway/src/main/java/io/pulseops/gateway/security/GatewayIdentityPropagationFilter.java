package io.pulseops.gateway.security;

import io.pulseops.common.security.GatewaySecurityHeaders;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.stream.Collectors;

/**
 * Propagates verified gateway authentication identity downstream via trusted headers.
 */
@Component
public class GatewayIdentityPropagationFilter implements GlobalFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .filter(Authentication::isAuthenticated)
                .map(auth -> {
                    String rawName = auth.getName();
                    String userId = (rawName == null || rawName.isBlank()) ? "anonymous" : rawName.trim();
                    String roles = auth.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .map(a -> a.startsWith(GatewaySecurityHeaders.ROLE_PREFIX)
                                    ? a.substring(GatewaySecurityHeaders.ROLE_PREFIX.length())
                                    : a)
                            .filter(r -> !r.isBlank())
                            .collect(Collectors.joining(","));
                    String effectiveRoles = roles.isBlank() ? "_NONE_" : roles;

                    ServerHttpRequest mutated = exchange.getRequest().mutate()
                            .headers(headers -> {
                                headers.remove(GatewaySecurityHeaders.HEADER_USER_ID);
                                headers.remove(GatewaySecurityHeaders.HEADER_ROLES);
                                headers.set(GatewaySecurityHeaders.HEADER_USER_ID, userId);
                                headers.set(GatewaySecurityHeaders.HEADER_ROLES, effectiveRoles);
                            })
                            .build();
                    return exchange.mutate().request(mutated).build();
                })
                .defaultIfEmpty(exchange)
                .flatMap(chain::filter);
    }
}
