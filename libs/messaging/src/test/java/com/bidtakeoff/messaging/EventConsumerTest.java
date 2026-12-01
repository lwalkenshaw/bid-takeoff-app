package com.bidtakeoff.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;

import tools.jackson.databind.json.JsonMapper;

class EventConsumerTest {

    record Body(String documentId) {
    }

    private final List<Long> pauses = new ArrayList<>();
    private final EventConsumer consumer = new EventConsumer(JsonMapper.builder().build(), 4, 500, pauses::add);

    private static Message message(String id, String body) {
        return MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8)).setMessageId(id).build();
    }

    @Test
    void handsTheHandlerTheEventIdAndTheParsedBody() {
        UUID id = UUID.randomUUID();
        List<String> seen = new ArrayList<>();

        consumer.handle(message(id.toString(), "{\"documentId\":\"doc_1\"}"), Body.class,
                (eventId, body) -> seen.add(eventId + " " + body.documentId()));

        assertThat(seen).containsExactly(id + " doc_1");
        assertThat(pauses).isEmpty();
    }

    @Test
    void logsUnderTheIdOfTheRequestThatCausedTheEventAndClearsItAfterwards() {
        Message message = MessageBuilder.withBody("{\"documentId\":\"doc_1\"}".getBytes(StandardCharsets.UTF_8))
                .setMessageId(UUID.randomUUID().toString()).setHeader("X-Request-Id", "req-123").build();
        List<String> seen = new ArrayList<>();

        consumer.handle(message, Body.class, (eventId, body) -> seen.add(org.slf4j.MDC.get("requestId")));

        assertThat(seen).containsExactly("req-123");
        assertThat(org.slf4j.MDC.get("requestId")).isNull();
    }

    @Test
    void retriesATemporaryFailureWithAGrowingPauseAndThenSucceeds() {
        int[] calls = {0};

        consumer.handle(message(UUID.randomUUID().toString(), "{\"documentId\":\"doc_1\"}"), Body.class, (eventId, body) -> {
            if (++calls[0] < 3) {
                throw new IllegalStateException("the database is restarting");
            }
        });

        assertThat(calls[0]).isEqualTo(3);
        assertThat(pauses).containsExactly(500L, 1000L);
    }

    @Test
    void parksTheMessageWhenEveryAttemptFailsInsteadOfDroppingOrLoopingOnIt() {
        int[] calls = {0};
        Message message = message(UUID.randomUUID().toString(), "{\"documentId\":\"doc_1\"}");

        // This exception type tells the listener container to reject without requeue, which
        // sends the message to the queue's dead-letter exchange.
        assertThatThrownBy(() -> consumer.handle(message, Body.class, (eventId, body) -> {
            calls[0]++;
            throw new IllegalStateException("still down");
        })).isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("Gave up on event");

        assertThat(calls[0]).isEqualTo(4);
        assertThat(pauses).containsExactly(500L, 1000L, 2000L);
    }

    @Test
    void parksAnUnreadableMessageAtOnceWithoutCallingTheHandler() {
        List<String> seen = new ArrayList<>();

        assertThatThrownBy(() -> consumer.handle(message(UUID.randomUUID().toString(), "not json"), Body.class,
                (eventId, body) -> seen.add("called"))).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> consumer.handle(message("not-a-uuid", "{}"), Body.class, (eventId, body) -> seen.add("called")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> consumer.handle(message(null, "{}"), Body.class, (eventId, body) -> seen.add("called")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(seen).isEmpty();
        assertThat(pauses).isEmpty();
    }
}
