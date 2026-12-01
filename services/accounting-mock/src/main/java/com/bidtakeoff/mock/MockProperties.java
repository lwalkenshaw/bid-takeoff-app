package com.bidtakeoff.mock;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("mock")
public record MockProperties(String apiKey, String webhookUrl, String webhookSecret, double failureRate,
        double lostResponseRate, double duplicateWebhookRate, long webhookDelayMs, double rateLimitBurst,
        double rateLimitPerSec) {
}
