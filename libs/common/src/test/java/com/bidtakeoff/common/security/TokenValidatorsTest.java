package com.bidtakeoff.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

class TokenValidatorsTest {

    private static final String ISSUER = "http://localhost:8081/realms/bid-takeoff";
    private final OAuth2TokenValidator<Jwt> validator = TokenValidators.issuerAndAudience(ISSUER, "bta-api");

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("user-1").issuer(ISSUER)
                .issuedAt(Instant.now().minusSeconds(10)).expiresAt(Instant.now().plusSeconds(300));
    }

    @Test
    void acceptsATokenFromOurRealmIssuedForThisApi() {
        assertThat(validator.validate(token().audience(List.of("bta-api", "account")).build()).hasErrors()).isFalse();
    }

    @Test
    void refusesATokenIssuedForAnotherApplicationInTheSameRealm() {
        var result = validator.validate(token().audience(List.of("account", "some-other-app")).build());

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).extracting(error -> error.getDescription()).contains("The token was not issued for bta-api");
    }

    @Test
    void refusesATokenWithNoAudienceAtAll() {
        assertThat(validator.validate(token().build()).hasErrors()).isTrue();
    }

    @Test
    void stillRefusesAnotherIssuerAndAnExpiredToken() {
        assertThat(validator.validate(token().audience(List.of("bta-api")).issuer("http://evil.example/realms/bid-takeoff").build()).hasErrors()).isTrue();
        assertThat(validator.validate(token().audience(List.of("bta-api"))
                .issuedAt(Instant.now().minusSeconds(900)).expiresAt(Instant.now().minusSeconds(600)).build()).hasErrors()).isTrue();
    }
}
