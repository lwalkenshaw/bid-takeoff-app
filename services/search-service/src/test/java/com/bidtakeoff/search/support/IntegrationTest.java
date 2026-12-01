package com.bidtakeoff.search.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The whole service against a real Postgres with pgvector, with no registry and no broker. The
 * real embedding model is switched off; tests that want vectors import a FakeEmbedder.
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
        "app.embeddings.recovery-ms=3600000",
        "app.embeddings.mode=off",
        "app.search.min-similarity=0.2",
        "app.llm.mode=replay",
        "app.llm.record-dir=target/test-fixtures"
})
@Import(TestContainers.class)
public @interface IntegrationTest {
}
