package com.bidtakeoff.sync.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    private static final String SECRET = "dev-webhook-secret";
    private static final String BODY = "{\"id\":\"evt_1\",\"type\":\"estimate.posted\"}";
    private static final Instant NOW = Instant.ofEpochSecond(1_800_000_000L);

    private static String problem(String header, String body, Instant now) {
        return WebhookSignature.problem(SECRET, header, body, now, 300);
    }

    @Test
    void acceptsABodySignedWithTheSharedSecret() {
        assertThat(problem(WebhookSignature.sign(SECRET, BODY, NOW.getEpochSecond()), BODY, NOW)).isNull();
    }

    @Test
    void refusesABodyThatWasChangedAfterSigning() {
        String header = WebhookSignature.sign(SECRET, BODY, NOW.getEpochSecond());

        assertThat(problem(header, BODY.replace("posted", "failed"), NOW)).isEqualTo("signature mismatch");
    }

    @Test
    void refusesASignatureMadeWithAnotherSecret() {
        assertThat(problem(WebhookSignature.sign("guess", BODY, NOW.getEpochSecond()), BODY, NOW)).isEqualTo("signature mismatch");
    }

    @Test
    void refusesAnOldEventEvenWithAValidSignatureSoItCannotBeReplayed() {
        String header = WebhookSignature.sign(SECRET, BODY, NOW.getEpochSecond());

        assertThat(problem(header, BODY, NOW.plusSeconds(301))).isEqualTo("timestamp outside tolerance");
        assertThat(problem(header, BODY, NOW.plusSeconds(299))).isNull();
    }

    @Test
    void theTimestampIsPartOfWhatIsSignedSoItCannotBeMovedForward() {
        String signed = WebhookSignature.sign(SECRET, BODY, NOW.getEpochSecond());
        String moved = signed.replace("t=" + NOW.getEpochSecond(), "t=" + (NOW.getEpochSecond() + 1000));

        assertThat(problem(moved, BODY, NOW.plusSeconds(1000))).isEqualTo("signature mismatch");
    }

    @Test
    void refusesMissingAndMalformedHeaders() {
        assertThat(problem(null, BODY, NOW)).isEqualTo("missing signature header");
        assertThat(problem("v1=abc", BODY, NOW)).isEqualTo("malformed signature header");
        assertThat(problem("t=" + NOW.getEpochSecond(), BODY, NOW)).isEqualTo("malformed signature header");
        assertThat(problem("t=" + NOW.getEpochSecond() + ",v1=not-hex", BODY, NOW)).isEqualTo("malformed signature");
        assertThat(problem("t=" + NOW.getEpochSecond() + ",v1=abcd", BODY, NOW)).isEqualTo("signature mismatch");
    }
}
