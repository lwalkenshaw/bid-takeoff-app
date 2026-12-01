package com.bidtakeoff.sync.accounting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.bidtakeoff.sync.SyncProperties;
import com.bidtakeoff.sync.support.StubAccounting;

import tools.jackson.databind.json.JsonMapper;

class AccountingClientTest {

    private static final String PAYLOAD = "{\"externalId\":\"doc_1\"}";

    private final StubAccounting accounting = new StubAccounting();
    private final AccountingClient client = client(accounting.url());

    private static AccountingClient client(String url) {
        return new AccountingClient(new SyncProperties(url, "the-key", "secret", 2000, 5, 500, 8000, 60000, 300),
                JsonMapper.builder().build());
    }

    @AfterEach
    void stop() {
        accounting.stop();
    }

    @Test
    void sendsThePayloadWithTheApiKeyAndTheIdempotencyKey() {
        accounting.reply(201, "{\"estimateId\":\"EST-00001\",\"status\":\"accepted\"}");

        AttemptResult result = client.createEstimate(PAYLOAD, "takeoff-doc_1");

        assertThat(result).isEqualTo(new AttemptResult.Accepted("EST-00001", false));
        assertThat(accounting.received()).containsExactly(new StubAccounting.Received("Bearer the-key", "takeoff-doc_1", PAYLOAD));
    }

    @Test
    void recognisesAReplayOfAnEstimateThatWasAlreadyCommitted() {
        accounting.reply(200, Map.of("Idempotent-Replayed", "true"), "{\"estimateId\":\"EST-00001\",\"status\":\"accepted\"}");

        assertThat(client.createEstimate(PAYLOAD, "k")).isEqualTo(new AttemptResult.Accepted("EST-00001", true));
    }

    @Test
    void serverErrorsAreWorthRetrying() {
        accounting.reply(503, "{\"error\":\"service temporarily unavailable\"}").reply(504, "{\"error\":\"gateway timeout\"}");

        assertThat(client.createEstimate(PAYLOAD, "k")).isInstanceOfSatisfying(AttemptResult.Retryable.class, retry -> {
            assertThat(retry.status()).isEqualTo(503);
            assertThat(retry.message()).startsWith("HTTP 503");
            assertThat(retry.retryAfter()).isNull();
        });
        assertThat(client.createEstimate(PAYLOAD, "k")).isInstanceOf(AttemptResult.Retryable.class);
    }

    @Test
    void aRateLimitSaysHowLongToWaitAndAnAbsurdWaitIsCapped() {
        accounting.reply(429, Map.of("Retry-After", "2"), "{}").reply(429, Map.of("Retry-After", "86400"), "{}");

        assertThat(((AttemptResult.Retryable) client.createEstimate(PAYLOAD, "k")).retryAfter()).isEqualTo(Duration.ofSeconds(2));
        assertThat(((AttemptResult.Retryable) client.createEstimate(PAYLOAD, "k")).retryAfter()).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void aRefusedRequestIsNeverRetried() {
        accounting.reply(422, "{\"error\":\"validation failed\"}").reply(401, "{\"error\":\"invalid api key\"}");

        assertThat(client.createEstimate(PAYLOAD, "k")).isEqualTo(new AttemptResult.Fatal(422, "HTTP 422: {\"error\":\"validation failed\"}"));
        assertThat(client.createEstimate(PAYLOAD, "k")).isInstanceOf(AttemptResult.Fatal.class);
    }

    @Test
    void noAnswerAtAllIsWorthRetrying() {
        accounting.stop();

        assertThat(client.createEstimate(PAYLOAD, "k")).isInstanceOfSatisfying(AttemptResult.Retryable.class, retry -> {
            assertThat(retry.status()).isNull();
            assertThat(retry.message()).startsWith("network error");
        });
    }

    @Test
    void aSuccessWithoutAnEstimateIdIsTreatedAsALostResponse() {
        accounting.reply(200, "{}");

        assertThat(client.createEstimate(PAYLOAD, "k")).isInstanceOf(AttemptResult.Retryable.class);
    }
}
