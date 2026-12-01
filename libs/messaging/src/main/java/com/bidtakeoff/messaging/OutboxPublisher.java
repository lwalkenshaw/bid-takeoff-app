package com.bidtakeoff.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Relays outbox rows to RabbitMQ.
 *
 * Why not publish straight from the code that saves the document: the database commit and the
 * broker send are two systems, and one can succeed while the other fails. Publish first and the
 * commit may fail (an event about a change that never happened). Commit first and the process
 * may die before the send (a change nobody hears about). Writing the event to a table in the
 * same transaction as the change makes them one atomic step; this class does the sending later
 * and retries until it works.
 *
 * "Works" means the broker confirmed the message, not that the socket accepted it: a row is only
 * marked published after a publisher confirm, so a broker that dies mid-send costs nothing.
 *
 * The cost is at-least-once delivery: if the send succeeds and marking the row fails, the event
 * goes out again. So every message carries the event id, and consumers ignore ids they have seen.
 */
@Component
public class OutboxPublisher {

    public static final String EXCHANGE = Events.EXCHANGE;

    private static final long CONFIRM_TIMEOUT_MS = 5000;
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxRepository outbox;
    private final RabbitTemplate rabbit;
    private final Clock clock;

    public OutboxPublisher(OutboxRepository outbox, RabbitTemplate rabbit, Clock clock) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.clock = clock;
    }

    /** One batch per tick. If a send throws, the transaction rolls back and the batch is retried. */
    @Scheduled(fixedDelayString = "${app.outbox.poll-ms:1000}")
    @Transactional
    public int publishBatch() {
        List<OutboxEvent> events = outbox.findTop50ByPublishedAtIsNullOrderByCreatedAt();
        if (events.isEmpty()) {
            return 0;
        }
        // One channel for the batch, then wait for the broker to confirm every message on it.
        // If any is not confirmed in time this throws, the transaction rolls back, and the
        // whole batch is sent again on the next tick.
        rabbit.invoke(operations -> {
            for (OutboxEvent event : events) {
                operations.send(EXCHANGE, event.getType(), message(event));
            }
            operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);
            return null;
        });
        events.forEach(event -> event.markPublished(clock.instant()));
        log.info("Published {} event(s)", events.size());
        return events.size();
    }

    private static Message message(OutboxEvent event) {
        MessageBuilder builder = MessageBuilder.withBody(event.getPayload().getBytes(StandardCharsets.UTF_8));
        if (event.getCorrelationId() != null) {
            builder.setHeader(OutboxEvent.CORRELATION_HEADER, event.getCorrelationId());
        }
        return builder
                .setContentType("application/json")
                .setMessageId(event.getId().toString())
                // The event type is also the routing key, so consumers bind to the types they care about.
                .setType(event.getType())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
    }
}
