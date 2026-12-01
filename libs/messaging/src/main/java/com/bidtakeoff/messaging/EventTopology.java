package com.bidtakeoff.messaging;

import java.time.Clock;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The exchange, every queue and every binding, declared by every service on its first connection.
 *
 * Publishers declare the consumers' queues too, on purpose: a topic exchange drops a message that
 * no queue is bound for, so if ingestion published before extraction had started and bound its
 * queue, the event would be lost. Declaring is idempotent, so whichever service connects first
 * creates the lot.
 */
@Configuration
public class EventTopology {

    @Bean
    Declarables eventDeclarables() {
        TopicExchange exchange = new TopicExchange(Events.EXCHANGE, true, false);
        Queue extraction = durable(Events.EXTRACTION_DOCUMENT_INGESTED_QUEUE);
        Queue search = durable(Events.SEARCH_DOCUMENT_INGESTED_QUEUE);
        Queue sync = durable(Events.SYNC_TAKEOFF_APPROVED_QUEUE);
        return new Declarables(exchange, extraction, search, sync,
                bind(extraction, exchange, Events.DOCUMENT_INGESTED),
                bind(search, exchange, Events.DOCUMENT_INGESTED),
                bind(sync, exchange, Events.TAKEOFF_APPROVED));
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    private static Queue durable(String name) {
        return QueueBuilder.durable(name).build();
    }

    private static Binding bind(Queue queue, TopicExchange exchange, String routingKey) {
        return BindingBuilder.bind(queue).to(exchange).with(routingKey);
    }
}
