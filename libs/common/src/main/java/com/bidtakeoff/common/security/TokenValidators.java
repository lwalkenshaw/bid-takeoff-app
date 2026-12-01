package com.bidtakeoff.common.security;

import java.util.List;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;

/** What a token must satisfy beyond a valid signature. Shared by the gateway and every service. */
public final class TokenValidators {

    private TokenValidators() {
    }

    /**
     * Not expired, from our realm, and meant for this API. Without the audience check, a token
     * that Keycloak issued to any other application in the realm would be accepted here too.
     */
    public static OAuth2TokenValidator<Jwt> issuerAndAudience(String issuer, String audience) {
        OAuth2TokenValidator<Jwt> forThisApi = token -> {
            List<String> audiences = token.getAudience();
            return audiences != null && audiences.contains(audience) ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                            "The token was not issued for " + audience, null));
        };
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), forThisApi);
    }
}
