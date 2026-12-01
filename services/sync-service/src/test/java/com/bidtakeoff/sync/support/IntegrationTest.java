package com.bidtakeoff.sync.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The whole service against a real Postgres, with no registry and no broker. The worker's timer
 * is effectively off: tests call runDue() themselves, and retries are due at once (no backoff).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.datasource.password=unused-the-test-container-supplies-it",
        "spring.rabbitmq.password=unused-no-broker-in-tests",
        "app.sync.accounting-api-key=test-key",
        "app.sync.webhook-secret=dev-webhook-secret",
        "management.health.rabbit.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "app.outbox.poll-ms=3600000",
        "app.sync.poll-ms=3600000",
        "app.sync.base-delay-ms=0",
        "app.sync.max-delay-ms=0",
        "app.sync.max-attempts=3",
        "app.sync.timeout-ms=2000"
})
@Import(TestContainers.class)
public @interface IntegrationTest {
}
