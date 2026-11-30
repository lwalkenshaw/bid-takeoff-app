package com.bidtakeoff.ingestion.outbox;

import java.time.Clock;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MessagingConfig {

    /** Durable topic exchange shared by all services. Declared on first connection to the broker. */
    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(OutboxPublisher.EXCHANGE, true, false);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
