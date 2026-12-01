package com.bidtakeoff.messaging;

import java.util.UUID;
import java.util.function.BiConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * What every listener does with a message before and after its own work: read the event id and
 * the body, try the handler a few times, and park the message if it still fails.
 *
 * A failure is usually temporary (the database is restarting), so the handler is retried with a
 * growing pause. When the attempts run out, or the message cannot be read at all, it is rejected
 * without requeue, and the queue's dead-letter exchange moves it to <queue>.dlq. Nothing is
 * dropped, and one bad message cannot block the queue or loop forever.
 */
@Component
public class EventConsumer {

    /** How the pause between attempts is taken; replaced in tests so they do not really wait. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

    private final JsonMapper json;
    private final int maxAttempts;
    private final long backoffMs;
    private final Sleeper sleeper;

    @Autowired
    public EventConsumer(JsonMapper json, @Value("${app.messaging.consumer.max-attempts:4}") int maxAttempts,
            @Value("${app.messaging.consumer.backoff-ms:500}") long backoffMs) {
        this(json, maxAttempts, backoffMs, Thread::sleep);
    }

    public EventConsumer(JsonMapper json, int maxAttempts, long backoffMs, Sleeper sleeper) {
        this.json = json;
        this.maxAttempts = maxAttempts;
        this.backoffMs = backoffMs;
        this.sleeper = sleeper;
    }

    /** @param handler receives the event id (for de-duplication) and the parsed body; must be safe to call again */
    public <T> void handle(Message message, Class<T> type, BiConsumer<UUID, T> handler) {
        UUID eventId;
        T body;
        try {
            eventId = UUID.fromString(message.getMessageProperties().getMessageId());
            body = json.readValue(message.getBody(), type);
        } catch (RuntimeException e) {
            // Trying again cannot make an unreadable message readable.
            log.error("Parking an unreadable {} message: {}", type.getSimpleName(), e.getMessage());
            throw new AmqpRejectAndDontRequeueException("Unreadable message", e);
        }
        // The id of the request that caused this event goes on every log line written while handling it.
        Object correlation = message.getMessageProperties().getHeaders().get(OutboxEvent.CORRELATION_HEADER);
        String previous = MDC.get(OutboxEvent.CORRELATION_KEY);
        if (correlation != null) {
            MDC.put(OutboxEvent.CORRELATION_KEY, correlation.toString());
        }
        try {
            attempt(eventId, body, handler);
        } finally {
            if (previous == null) {
                MDC.remove(OutboxEvent.CORRELATION_KEY);
            } else {
                MDC.put(OutboxEvent.CORRELATION_KEY, previous);
            }
        }
    }

    private <T> void attempt(UUID eventId, T body, BiConsumer<UUID, T> handler) {
        for (int attempt = 1; ; attempt++) {
            try {
                handler.accept(eventId, body);
                return;
            } catch (RuntimeException e) {
                if (attempt >= maxAttempts) {
                    log.error("Parking event {} after {} attempts: {}", eventId, attempt, e.getMessage());
                    throw new AmqpRejectAndDontRequeueException("Gave up on event " + eventId, e);
                }
                long pause = backoffMs * (1L << (attempt - 1));
                log.warn("Event {} failed (attempt {} of {}), trying again in {} ms: {}", eventId, attempt, maxAttempts, pause,
                        e.getMessage());
                try {
                    sleeper.sleep(pause);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AmqpRejectAndDontRequeueException("Interrupted while handling event " + eventId, e);
                }
            }
        }
    }
}
