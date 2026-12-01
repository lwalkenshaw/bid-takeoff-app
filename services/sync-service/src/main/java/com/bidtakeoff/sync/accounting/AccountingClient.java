package com.bidtakeoff.sync.accounting;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.bidtakeoff.common.trace.RequestId;
import com.bidtakeoff.sync.SyncProperties;

import tools.jackson.databind.json.JsonMapper;

/**
 * Makes exactly one attempt to post an estimate and classifies the outcome. It never retries
 * itself: the retry schedule lives in the database (see SyncJob), so it survives a restart.
 *
 * The same Idempotency-Key goes out on every attempt for a document, so a request that timed out
 * after accounting committed it cannot create a second estimate.
 */
@Component
public class AccountingClient {

    private static final Duration MAX_RETRY_AFTER = Duration.ofSeconds(60);

    private final SyncProperties properties;
    private final JsonMapper json;
    private final HttpClient http;

    public AccountingClient(SyncProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(properties.timeoutMs())).build();
    }

    public AttemptResult createEstimate(String payloadJson, String idempotencyKey) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(properties.accountingUrl() + "/v1/estimates"));
        if (RequestId.current() != null) {
            // So accounting's logs and ours can be matched up when a posting is disputed.
            builder.header(RequestId.HEADER, RequestId.current());
        }
        HttpRequest request = builder
                .timeout(Duration.ofMillis(properties.timeoutMs()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.accountingApiKey())
                .header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofString(payloadJson)).build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new AttemptResult.Retryable(null, "interrupted", null);
        } catch (IOException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new AttemptResult.Retryable(null, "network error: " + reason, null);
        }

        int status = response.statusCode();
        String body = response.body() == null ? "" : response.body();
        if (status >= 200 && status < 300) {
            try {
                Object estimateId = json.readValue(body, Map.class).get("estimateId");
                if (estimateId instanceof String id && !id.isBlank()) {
                    boolean replayed = response.headers().firstValue("Idempotent-Replayed").map("true"::equals).orElse(false);
                    return new AttemptResult.Accepted(id, replayed);
                }
            } catch (RuntimeException e) {
                // falls through: a 2xx we cannot read is treated like a lost response
            }
            return new AttemptResult.Retryable(status, "HTTP " + status + " without an estimateId", null);
        }
        String message = "HTTP " + status + ": " + (body.length() > 300 ? body.substring(0, 300) : body);
        if (status == 429 || status >= 500) {
            return new AttemptResult.Retryable(status, message, status == 429 ? retryAfter(response) : null);
        }
        // Any other 4xx: a bad payload or a bad key. Retrying would only burn rate limit.
        return new AttemptResult.Fatal(status, message);
    }

    private static Duration retryAfter(HttpResponse<?> response) {
        return response.headers().firstValue("Retry-After").map(value -> {
            try {
                Duration wait = Duration.ofSeconds(Long.parseLong(value.trim()));
                return wait.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : wait;
            } catch (NumberFormatException e) {
                return null;
            }
        }).orElse(null);
    }
}
