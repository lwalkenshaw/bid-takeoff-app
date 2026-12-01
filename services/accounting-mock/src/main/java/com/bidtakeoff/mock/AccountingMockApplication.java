package com.bidtakeoff.mock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * A deliberately unreliable stand-in for an accounting system's API. It is not any real vendor's
 * API. It exists so the sync service's retries, idempotency and webhook handling can be shown and
 * tested end to end: it fails at random, loses responses after committing, rate limits, and
 * delivers webhooks twice.
 */
@SpringBootApplication
@EnableConfigurationProperties(MockProperties.class)
public class AccountingMockApplication {

    public static void main(String[] args) {
        SpringApplication.run(AccountingMockApplication.class, args);
    }
}
