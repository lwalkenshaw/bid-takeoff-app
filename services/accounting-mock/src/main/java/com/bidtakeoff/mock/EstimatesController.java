package com.bidtakeoff.mock;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

@RestController
public class EstimatesController {

    private static final Logger log = LoggerFactory.getLogger(EstimatesController.class);

    private final MockProperties properties;
    private final WebhookSender webhooks;
    private final JsonMapper json;
    private final Map<String, Estimate> byIdempotencyKey = new HashMap<>();
    private final List<Estimate> estimates = new ArrayList<>();
    private DoubleSupplier random = () -> ThreadLocalRandom.current().nextDouble();
    private double tokens;
    private long lastRefillNanos = System.nanoTime();

    public EstimatesController(MockProperties properties, WebhookSender webhooks, JsonMapper json) {
        this.properties = properties;
        this.webhooks = webhooks;
        this.json = json;
        this.tokens = properties.rateLimitBurst();
    }

    /** For tests: a fixed sequence instead of chance. */
    void setRandom(DoubleSupplier random) {
        this.random = random;
    }

    @GetMapping("/v1/estimates")
    public synchronized List<Estimate> list() {
        return List.copyOf(estimates);
    }

    @PostMapping("/v1/estimates")
    public synchronized ResponseEntity<Map<String, Object>> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody String body) {
        if (!("Bearer " + properties.apiKey()).equals(authorization)) {
            return error(401, "invalid api key");
        }
        if (key == null || key.isBlank()) {
            return error(400, "Idempotency-Key header is required");
        }
        Long retryAfter = takeToken();
        if (retryAfter != null) {
            log.info("429 for {}, retry after {}s", key, retryAfter);
            return ResponseEntity.status(429).header("Retry-After", String.valueOf(retryAfter))
                    .body(Map.of("error", "rate limit exceeded"));
        }

        String payloadHash = sha256(body);
        Estimate existing = byIdempotencyKey.get(key);
        if (existing != null) {
            if (!existing.payloadHash().equals(payloadHash)) {
                return error(409, "Idempotency-Key was already used with a different payload");
            }
            log.info("replay for {} -> {}", key, existing.estimateId());
            return ResponseEntity.ok().header("Idempotent-Replayed", "true")
                    .body(Map.of("estimateId", existing.estimateId(), "status", existing.getStatus()));
        }

        if (random.getAsDouble() < properties.failureRate()) {
            log.info("simulated 503 for {}", key);
            return error(503, "service temporarily unavailable");
        }

        Map<?, ?> payload;
        try {
            payload = json.readValue(body, Map.class);
        } catch (RuntimeException e) {
            return error(422, "validation failed: the body is not a JSON object");
        }
        List<String> issues = validate(payload);
        if (!issues.isEmpty()) {
            return ResponseEntity.status(422).body(Map.of("error", "validation failed", "issues", issues));
        }

        Estimate estimate = new Estimate(String.format("EST-%05d", estimates.size() + 1), (String) payload.get("externalId"),
                payloadHash, ((List<?>) payload.get("lines")).size());
        byIdempotencyKey.put(key, estimate);
        estimates.add(estimate);
        webhooks.schedulePosted(estimate, random);

        if (random.getAsDouble() < properties.lostResponseRate()) {
            log.info("committed {} but simulating a lost response (504)", estimate.estimateId());
            return error(504, "gateway timeout");
        }
        log.info("accepted {} ({} lines) for {}", estimate.estimateId(), estimate.getLineCount(), key);
        return ResponseEntity.status(201).body(Map.of("estimateId", estimate.estimateId(), "status", estimate.getStatus()));
    }

    /** Returns null when the request may proceed, otherwise the seconds to wait. */
    private Long takeToken() {
        long now = System.nanoTime();
        tokens = Math.min(properties.rateLimitBurst(), tokens + (now - lastRefillNanos) / 1e9 * properties.rateLimitPerSec());
        lastRefillNanos = now;
        if (tokens >= 1) {
            tokens -= 1;
            return null;
        }
        return (long) Math.ceil((1 - tokens) / properties.rateLimitPerSec());
    }

    static List<String> validate(Map<?, ?> payload) {
        List<String> issues = new ArrayList<>();
        if (!(payload.get("externalId") instanceof String id) || id.isBlank()) {
            issues.add("externalId: required");
        }
        if (!(payload.get("projectName") instanceof String name) || name.isBlank()) {
            issues.add("projectName: required");
        }
        if (!(payload.get("lines") instanceof List<?> lines) || lines.isEmpty()) {
            issues.add("lines: at least one line is required");
        } else {
            for (int i = 0; i < lines.size(); i++) {
                if (!(lines.get(i) instanceof Map<?, ?> line) || !(line.get("lineNo") instanceof Number)
                        || !(line.get("itemCode") instanceof String) || !(line.get("description") instanceof String)
                        || !(line.get("quantity") instanceof Number quantity) || quantity.doubleValue() <= 0
                        || !(line.get("unit") instanceof String)) {
                    issues.add("lines[" + i + "]: needs lineNo, itemCode, description, a quantity above 0 and a unit");
                }
            }
        }
        return issues;
    }

    private static ResponseEntity<Map<String, Object>> error(int status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
