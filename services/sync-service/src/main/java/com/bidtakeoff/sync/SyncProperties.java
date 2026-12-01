package com.bidtakeoff.sync;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param maxAttempts  attempts before a job is marked failed and left for a person to retry
 * @param baseDelayMs  first retry delay; doubles each attempt, with jitter, up to maxDelayMs
 * @param leaseMs      how long an attempt may run before another worker may take the job over
 */
@ConfigurationProperties("app.sync")
public record SyncProperties(String accountingUrl, String accountingApiKey, String webhookSecret, long timeoutMs,
        int maxAttempts, long baseDelayMs, long maxDelayMs, long leaseMs, long webhookToleranceSeconds) {
}
