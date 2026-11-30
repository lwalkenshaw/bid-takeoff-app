package com.bidtakeoff.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class KeycloakRealmRoleConverterTest {

    private final KeycloakRealmRoleConverter converter = new KeycloakRealmRoleConverter();

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token").header("alg", "none").subject("user-1");
    }

    @Test
    void mapsRealmRolesToRoleAuthorities() {
        Jwt jwt = token().claim("realm_access", Map.of("roles", List.of("estimator", "offline_access"))).build();

        assertThat(converter.convert(jwt)).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_estimator", "ROLE_offline_access");
    }

    @Test
    void aTokenWithNoRealmRolesHasNoAuthorities() {
        assertThat(converter.convert(token().build())).isEmpty();
    }

    @Test
    void ignoresAMalformedRolesClaimInsteadOfFailing() {
        Jwt jwt = token().claim("realm_access", Map.of("roles", "estimator")).build();

        assertThat(converter.convert(jwt)).isEmpty();
    }
}
