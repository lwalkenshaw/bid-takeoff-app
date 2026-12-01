package com.bidtakeoff.ingestion.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The whole service against a real Postgres, with no registry and no broker. Tests declare a
 * mock RabbitTemplate, and call the outbox publisher themselves instead of waiting for its timer.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.datasource.password=unused-the-test-container-supplies-it",
        "spring.rabbitmq.password=unused-no-broker-in-tests",
        "management.health.rabbit.enabled=false",
        "app.outbox.poll-ms=3600000",
        "app.ingestion.recovery-ms=3600000",
        "app.ingestion.data-dir=target/test-data"
})
@Import(TestContainers.class)
public @interface IntegrationTest {
}
