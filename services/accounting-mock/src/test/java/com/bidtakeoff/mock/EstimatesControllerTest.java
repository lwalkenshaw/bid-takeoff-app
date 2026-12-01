package com.bidtakeoff.mock;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import tools.jackson.databind.json.JsonMapper;

class EstimatesControllerTest {

    private static final String AUTH = "Bearer key";
    private static final String BODY = """
            {"externalId":"doc_1","projectName":"Roof","lines":[{"lineNo":1,"itemCode":"07 41 13","description":"Panels","quantity":12450,"unit":"SF","memo":"R-1"}]}""";

    private final Deque<Double> chances = new ArrayDeque<>();
    private EstimatesController controller;

    @BeforeEach
    void setUp() {
        // No webhook URL, a generous rate limit, and the failure rates decided by each test.
        MockProperties properties = new MockProperties("key", "", "secret", 0.5, 0.5, 0, 0, 100, 100);
        JsonMapper json = JsonMapper.builder().build();
        controller = new EstimatesController(properties, new WebhookSender(properties, json), json);
        controller.setRandom(() -> chances.isEmpty() ? 0.99 : chances.poll());
    }

    private ResponseEntity<Map<String, Object>> post(String key, String body) {
        return controller.create(AUTH, key, body);
    }

    @Test
    void acceptsAValidEstimateAndNumbersIt() {
        ResponseEntity<Map<String, Object>> response = post("k1", BODY);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody()).containsEntry("estimateId", "EST-00001").containsEntry("status", "accepted");
        assertThat(controller.list()).hasSize(1);
    }

    @Test
    void theSameKeyAndPayloadReturnsTheFirstEstimateInsteadOfCreatingAnother() {
        post("k1", BODY);

        ResponseEntity<Map<String, Object>> replay = post("k1", BODY);

        assertThat(replay.getStatusCode().value()).isEqualTo(200);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody()).containsEntry("estimateId", "EST-00001");
        assertThat(controller.list()).hasSize(1);
    }

    @Test
    void theSameKeyWithADifferentPayloadIsAConflict() {
        post("k1", BODY);

        assertThat(post("k1", BODY.replace("12450", "99")).getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void aSimulatedOutageCommitsNothing() {
        chances.add(0.1); // below the failure rate

        assertThat(post("k1", BODY).getStatusCode().value()).isEqualTo(503);
        assertThat(controller.list()).isEmpty();
    }

    @Test
    void aLostResponseHasCommittedSoTheRetryIsAReplayNotADuplicate() {
        chances.addAll(List.of(0.99, 0.1)); // no outage, then the response is lost

        assertThat(post("k1", BODY).getStatusCode().value()).isEqualTo(504);
        assertThat(controller.list()).hasSize(1);
        assertThat(post("k1", BODY).getStatusCode().value()).isEqualTo(200);
        assertThat(controller.list()).hasSize(1);
    }

    @Test
    void refusesAWrongKeyAMissingIdempotencyKeyAndABadPayload() {
        assertThat(controller.create("Bearer wrong", "k1", BODY).getStatusCode().value()).isEqualTo(401);
        assertThat(controller.create(AUTH, null, BODY).getStatusCode().value()).isEqualTo(400);
        ResponseEntity<Map<String, Object>> invalid = post("k2", "{\"externalId\":\"doc_1\",\"projectName\":\"Roof\",\"lines\":[]}");
        assertThat(invalid.getStatusCode().value()).isEqualTo(422);
        assertThat(invalid.getBody().get("issues").toString()).contains("at least one line");
    }

    @Test
    void rateLimitsWithARetryAfterHeader() {
        MockProperties tight = new MockProperties("key", "", "secret", 0, 0, 0, 0, 1, 0.5);
        JsonMapper json = JsonMapper.builder().build();
        EstimatesController limited = new EstimatesController(tight, new WebhookSender(tight, json), json);

        assertThat(limited.create(AUTH, "k1", BODY).getStatusCode().value()).isEqualTo(201);
        ResponseEntity<Map<String, Object>> second = limited.create(AUTH, "k2", BODY);
        assertThat(second.getStatusCode().value()).isEqualTo(429);
        assertThat(Integer.parseInt(second.getHeaders().getFirst("Retry-After"))).isBetween(1, 2);
    }

    @Test
    void signsWebhooksWithTheTimestampAndTheBody() {
        String signature = WebhookSender.sign("secret", "{\"id\":\"evt_1\"}", 1700000000L);

        assertThat(signature).startsWith("t=1700000000,v1=").hasSize("t=1700000000,v1=".length() + 64);
        assertThat(WebhookSender.sign("secret", "{\"id\":\"evt_2\"}", 1700000000L)).isNotEqualTo(signature);
        assertThat(WebhookSender.sign("other", "{\"id\":\"evt_1\"}", 1700000000L)).isNotEqualTo(signature);
    }
}
