package com.bidtakeoff.common.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where tokens come from. Two addresses on purpose: the issuer is the address the browser used to
 * log in (it is written into the token), while the key set is fetched over the internal network.
 * In Docker those differ (localhost:8081 versus keycloak:8080).
 */
@ConfigurationProperties("app.security")
public record SecurityProperties(String issuer, String jwkSetUri, String audience, List<String> publicPaths) {

    /**
     * @param audience    the name this API goes by in a token's "aud" claim. A token issued for
     *                    some other application in the same realm is refused, even with a valid
     *                    signature and the right role.
     * @param publicPaths paths that need no token because the caller authenticates another way,
     *                    such as a webhook verified by its signature. Empty for most services.
     */
    public SecurityProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
    }
}
