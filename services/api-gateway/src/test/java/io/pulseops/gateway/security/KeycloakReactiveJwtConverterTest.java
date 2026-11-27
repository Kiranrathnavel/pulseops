package io.pulseops.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KeycloakReactiveJwtConverterTest {

    private final KeycloakReactiveJwtConverter converter = new KeycloakReactiveJwtConverter();

    @Test
    void extractsRealmAccessRolesAndPreferredUsername() {
        Jwt jwt = Jwt.withTokenValue("mock-jwt")
                .header("alg", "RS256")
                .subject("sub-1")
                .claim("preferred_username", "admin@pulseops.io")
                .claim("realm_access", Map.of("roles", List.of("ADMIN", "OPERATOR")))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();

        AbstractAuthenticationToken auth = converter.convert(jwt).block();

        assertThat(auth).isNotNull();
        assertThat(auth.getName()).isEqualTo("admin@pulseops.io");
        assertThat(auth.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_ADMIN", "ROLE_OPERATOR");
    }
}
