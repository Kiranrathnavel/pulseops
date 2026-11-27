package io.pulseops.gateway.security;

import io.pulseops.common.security.GatewaySecurityHeaders;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class KeycloakReactiveJwtConverter implements Converter<Jwt, Mono<AbstractAuthenticationToken>> {

    @Override
    public Mono<AbstractAuthenticationToken> convert(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();

        Object realmAccessObj = jwt.getClaim("realm_access");
        if (realmAccessObj instanceof Map<?, ?> realmAccess) {
            extractRoles(realmAccess.get("roles"), authorities);
        }
        extractRoles(jwt.getClaim("roles"), authorities);

        String principal = resolvePrincipalName(jwt);
        return Mono.just(new JwtAuthenticationToken(jwt, authorities, principal));
    }

    private void extractRoles(Object rolesObj, Set<GrantedAuthority> authorities) {
        if (rolesObj instanceof Collection<?> roles) {
            for (Object role : roles) {
                if (role != null) {
                    String normalized = role.toString().trim().toUpperCase(Locale.ROOT);
                    if (!normalized.isEmpty()) {
                        authorities.add(new SimpleGrantedAuthority(
                                normalized.startsWith(GatewaySecurityHeaders.ROLE_PREFIX)
                                        ? normalized
                                        : GatewaySecurityHeaders.ROLE_PREFIX + normalized
                        ));
                    }
                }
            }
        }
    }

    private String resolvePrincipalName(Jwt jwt) {
        String preferredUsername = jwt.getClaimAsString("preferred_username");
        if (preferredUsername != null && !preferredUsername.isBlank()) {
            return preferredUsername;
        }
        String email = jwt.getClaimAsString("email");
        if (email != null && !email.isBlank()) {
            return email;
        }
        return jwt.getSubject();
    }
}
