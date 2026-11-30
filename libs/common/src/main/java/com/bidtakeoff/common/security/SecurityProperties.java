package com.bidtakeoff.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where tokens come from. Two addresses on purpose: the issuer is the address the browser used to
 * log in (it is written into the token), while the key set is fetched over the internal network.
 * In Docker those differ (localhost:8081 versus keycloak:8080).
 */
@ConfigurationProperties("app.security")
public record SecurityProperties(String issuer, String jwkSetUri) {
}
