package com.bidtakeoff.sync.webhook;

import java.time.Clock;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.bidtakeoff.sync.SyncProperties;
import com.bidtakeoff.sync.job.SyncService;

import tools.jackson.databind.json.JsonMapper;

/**
 * The one route with no bearer token: accounting is not a logged-in user. It proves who it is by
 * signing each request with a shared secret instead.
 */
@RestController
class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final SyncService sync;
    private final SyncProperties properties;
    private final JsonMapper json;
    private final Clock clock;

    WebhookController(SyncService sync, SyncProperties properties, JsonMapper json, Clock clock) {
        this.sync = sync;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Order matters: verify the signature over the raw bytes first, then parse, then de-duplicate.
     * A duplicate is answered 200, so the sender stops retrying it.
     */
    @PostMapping("/webhooks/accounting")
    Map<String, Object> receive(@RequestHeader(value = WebhookSignature.HEADER, required = false) String signature,
            @RequestBody(required = false) String rawBody) {
        String body = rawBody == null ? "" : rawBody;
        String problem = WebhookSignature.problem(properties.webhookSecret(), signature, body, clock.instant(),
                properties.webhookToleranceSeconds());
        if (problem != null) {
            log.warn("Rejected webhook: {}", problem);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, problem);
        }
        String id;
        String type;
        String documentId;
        String estimateId;
        String reason;
        try {
            Map<?, ?> event = json.readValue(body, Map.class);
            Map<?, ?> data = (Map<?, ?>) event.get("data");
            id = (String) event.get("id");
            type = (String) event.get("type");
            documentId = (String) data.get("externalId");
            estimateId = (String) data.get("estimateId");
            reason = (String) data.get("reason");
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unrecognised event shape");
        }
        if (id == null || documentId == null || estimateId == null
                || !("estimate.posted".equals(type) || "estimate.failed".equals(type))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unrecognised event shape");
        }
        SyncService.WebhookOutcome outcome = sync.applyWebhook(id, type, documentId, estimateId, reason);
        log.info("Webhook {} ({}): {}", id, type, outcome);
        return Map.of("received", true, "result", outcome.name().toLowerCase());
    }
}
