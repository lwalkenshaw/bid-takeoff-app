package com.bidtakeoff.mock;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/** Tells the caller, a little later, that an estimate was posted. Sometimes says it twice. */
@Component
public class WebhookSender {

    public static final String SIGNATURE_HEADER = "X-Accounting-Signature";

    private static final Logger log = LoggerFactory.getLogger(WebhookSender.class);

    private final MockProperties properties;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "webhooks");
        thread.setDaemon(true);
        return thread;
    });

    public WebhookSender(MockProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
    }

    /** "t=<unix seconds>,v1=<hex hmac-sha256 of t.body>": the timestamp is signed, so an old event cannot be replayed. */
    public static String sign(String secret, String body, long timestampSeconds) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((timestampSeconds + "." + body).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestampSeconds + ",v1=" + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void schedulePosted(Estimate estimate, DoubleSupplier random) {
        if (properties.webhookUrl() == null || properties.webhookUrl().isBlank()) {
            return;
        }
        scheduler.schedule(() -> {
            estimate.markPosted();
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("id", "evt_" + UUID.randomUUID());
            event.put("type", "estimate.posted");
            event.put("createdAt", Instant.now().toString());
            event.put("data", Map.of("estimateId", estimate.estimateId(), "externalId", estimate.externalId()));
            String body = json.writeValueAsString(event);
            int copies = random.getAsDouble() < properties.duplicateWebhookRate() ? 2 : 1;
            for (int copy = 1; copy <= copies; copy++) {
                deliver(body, (String) event.get("id"), copy);
            }
        }, properties.webhookDelayMs(), TimeUnit.MILLISECONDS);
    }

    private void deliver(String body, String eventId, int copy) {
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(properties.webhookUrl()))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .header(SIGNATURE_HEADER, sign(properties.webhookSecret(), body, Instant.now().getEpochSecond()))
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                log.info("webhook {} copy {} -> {}", eventId, copy, status);
                if (status >= 200 && status < 300) {
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("webhook {} delivery failed: {}", eventId, e.getMessage());
            }
            try {
                Thread.sleep(1000L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
