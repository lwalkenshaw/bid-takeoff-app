package com.bidtakeoff.extraction.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The whole service against a real Postgres, with no registry and no broker: the listener is not
 * started, tests hand it messages directly, and the model is the recorded one (replay mode).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.datasource.password=unused-the-test-container-supplies-it",
        "spring.rabbitmq.password=unused-no-broker-in-tests",
        "management.health.rabbit.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "app.outbox.poll-ms=3600000",
        "app.extraction.recovery-ms=3600000",
        "app.llm.mode=replay",
        "app.llm.record-dir=target/test-fixtures"
})
@Import(TestContainers.class)
public @interface IntegrationTest {
}
