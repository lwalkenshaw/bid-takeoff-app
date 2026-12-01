package com.bidtakeoff.messaging;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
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
        DirectExchange deadLetters = new DirectExchange(Events.DEAD_LETTER_EXCHANGE, true, false);
        List<Declarable> declarables = new ArrayList<>(List.of(exchange, deadLetters));
        Map<String, String> queues = Map.of(
                Events.EXTRACTION_DOCUMENT_INGESTED_QUEUE, Events.DOCUMENT_INGESTED,
                Events.SEARCH_DOCUMENT_INGESTED_QUEUE, Events.DOCUMENT_INGESTED,
                Events.SYNC_TAKEOFF_APPROVED_QUEUE, Events.TAKEOFF_APPROVED);
        queues.forEach((name, routingKey) -> {
            // A message the consumer rejects is routed to <queue>.dlq instead of being thrown away.
            Queue queue = QueueBuilder.durable(name).deadLetterExchange(Events.DEAD_LETTER_EXCHANGE)
                    .deadLetterRoutingKey(name).build();
            Queue parked = QueueBuilder.durable(name + Events.DEAD_LETTER_SUFFIX).build();
            declarables.add(queue);
            declarables.add(parked);
            declarables.add(BindingBuilder.bind(queue).to(exchange).with(routingKey));
            declarables.add(BindingBuilder.bind(parked).to(deadLetters).with(name));
        });
        return new Declarables(declarables);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
