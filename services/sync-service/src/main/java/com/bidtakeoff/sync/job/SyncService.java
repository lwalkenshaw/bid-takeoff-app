package com.bidtakeoff.sync.job;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.bidtakeoff.common.trace.RequestId;
import com.bidtakeoff.messaging.ProcessedEvent;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.messaging.TakeoffApprovedPayload;
import com.bidtakeoff.sync.SyncProperties;
import com.bidtakeoff.sync.accounting.AccountingClient;
import com.bidtakeoff.sync.accounting.AttemptResult;
import com.bidtakeoff.sync.accounting.Backoff;
import com.bidtakeoff.sync.job.SyncViews.HistoryEntry;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class SyncService {

    public enum WebhookOutcome { APPLIED, DUPLICATE, UNKNOWN_DOCUMENT }

    private static final Logger log = LoggerFactory.getLogger(SyncService.class);

    private final SyncJobRepository jobs;
    private final ProcessedEventRepository processed;
    private final AccountingClient accounting;
    private final SyncProperties properties;
    private final TransactionTemplate transaction;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public SyncService(SyncJobRepository jobs, ProcessedEventRepository processed, AccountingClient accounting,
            SyncProperties properties, TransactionTemplate transaction, JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jobs = jobs;
        this.processed = processed;
        this.accounting = accounting;
        this.properties = properties;
        this.transaction = transaction;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Queues an approved takeoff for posting. Returns false when this event was already handled. */
    @Transactional
    public boolean accept(UUID eventId, TakeoffApprovedPayload takeoff) {
        if (processed.existsById(eventId)) {
            return false;
        }
        processed.save(new ProcessedEvent(eventId, clock.instant()));
        if (jobs.existsById(takeoff.documentId())) {
            return true; // a takeoff is approved once; a second event for it changes nothing
        }
        Map<String, Object> estimate = new LinkedHashMap<>();
        estimate.put("externalId", takeoff.documentId());
        estimate.put("projectName", takeoff.projectName());
        estimate.put("lines", takeoff.lines());
        SyncJob job = new SyncJob(takeoff.documentId(), takeoff.projectName(), takeoff.approvedBy(),
                json.writeValueAsString(estimate), takeoff.lines().size(), clock.instant());
        note(job, "Queued " + takeoff.lines().size() + " line(s), approved by " + takeoff.approvedBy());
        jobs.save(job);
        return true;
    }

    private record Claim(String documentId, String payloadJson, String idempotencyKey, int attempt, String requestId) {
    }

    /**
     * Makes one attempt for every job that is due. Claiming and recording are two short
     * transactions with the HTTP call between them, so no database connection or row lock is
     * held while waiting on accounting. If the service dies mid-attempt, the lease expires and
     * the job is tried again; the idempotency key makes that safe.
     */
    public int runDue() {
        List<Claim> claims = transaction.execute(status -> {
            Instant now = clock.instant();
            List<Claim> taken = new ArrayList<>();
            for (SyncJob job : jobs.findTop10ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(SyncStatus.PENDING, now)) {
                int attempt = job.claim(now, now.plusMillis(properties.leaseMs()));
                taken.add(new Claim(job.getDocumentId(), job.getPayloadJson(), job.getIdempotencyKey(), attempt, job.getCorrelationId()));
            }
            return taken;
        });
        for (Claim claim : claims) {
            // The attempt happens on a timer thread, long after the approval; put its id back on the logs.
            RequestId.with(claim.requestId(), () -> {
                AttemptResult result = accounting.createEstimate(claim.payloadJson(), claim.idempotencyKey());
                transaction.executeWithoutResult(status -> jobs.findById(claim.documentId())
                        .ifPresent(job -> record(job, claim.attempt(), result)));
            });
        }
        return claims.size();
    }

    private void record(SyncJob job, int attempt, AttemptResult result) {
        Instant now = clock.instant();
        switch (result) {
            case AttemptResult.Accepted accepted -> {
                job.accepted(accepted.estimateId(), now);
                note(job, "Attempt " + attempt + ": accepted as " + accepted.estimateId()
                        + (accepted.replayed() ? " (idempotent replay: an earlier attempt had already been committed)" : "")
                        + (job.getStatus() == SyncStatus.POSTED ? "" : "; waiting for the posted webhook"));
            }
            case AttemptResult.Fatal fatal -> {
                job.failed(fatal.message(), now);
                note(job, "Attempt " + attempt + ": " + fatal.message() + ". Not retried: the request itself was refused.");
            }
            case AttemptResult.Retryable retryable -> {
                if (job.getStatus() != SyncStatus.PENDING) {
                    // The webhook arrived while this attempt was in flight; there is nothing left to retry.
                    note(job, "Attempt " + attempt + ": " + retryable.message() + " (already " + job.getStatus().name().toLowerCase() + ")");
                } else if (attempt >= properties.maxAttempts()) {
                    job.failed("Gave up after " + attempt + " attempts. Last error: " + retryable.message(), now);
                    note(job, "Attempt " + attempt + ": " + retryable.message() + ". Gave up.");
                } else {
                    Duration wait = retryable.retryAfter() != null ? retryable.retryAfter()
                            : Backoff.delay(attempt, properties.baseDelayMs(), properties.maxDelayMs(),
                                    () -> ThreadLocalRandom.current().nextDouble());
                    job.retryAt(now.plus(wait), retryable.message(), now);
                    note(job, "Attempt " + attempt + ": " + retryable.message() + "; retrying in " + wait.toMillis() + " ms"
                            + (retryable.retryAfter() != null ? " (Retry-After)" : ""));
                }
            }
        }
        log.info("{}: {}", job.getDocumentId(), history(job).getLast().event());
    }

    /** Applies a webhook whose signature has already been verified. A repeat delivery changes nothing. */
    @Transactional
    public WebhookOutcome applyWebhook(String eventId, String type, String documentId, String estimateId, String reason) {
        // The insert is the de-duplication: of two deliveries of the same event, only one adds the row.
        int inserted = jdbc.update("INSERT INTO sync.webhook_event (id, received_at) VALUES (?, ?) ON CONFLICT (id) DO NOTHING",
                eventId, java.sql.Timestamp.from(clock.instant()));
        if (inserted == 0) {
            return WebhookOutcome.DUPLICATE;
        }
        SyncJob job = jobs.findById(documentId).orElse(null);
        if (job == null) {
            return WebhookOutcome.UNKNOWN_DOCUMENT;
        }
        if ("estimate.posted".equals(type)) {
            job.posted(estimateId, clock.instant());
            note(job, "Posted in accounting (" + estimateId + "), confirmed by webhook " + eventId);
        } else {
            String why = reason == null || reason.isBlank() ? "Posting failed in accounting" : reason;
            job.failed(why, clock.instant());
            note(job, "Accounting rejected posting: " + why);
        }
        return WebhookOutcome.APPLIED;
    }

    @Transactional
    public void retry(String documentId, String by) {
        SyncJob job = find(documentId);
        if (job.getStatus() != SyncStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only a failed sync can be retried; this one is " + job.getStatus().name().toLowerCase());
        }
        job.retryNow(clock.instant());
        note(job, "Retry requested by " + by);
    }

    @Transactional(readOnly = true)
    public SyncViews.Job get(String documentId) {
        return view(find(documentId));
    }

    @Transactional(readOnly = true)
    public List<SyncViews.Job> list() {
        return jobs.findAllByOrderByCreatedAtDesc().stream().map(this::view).toList();
    }

    private SyncJob find(String documentId) {
        return jobs.findById(documentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "No sync for document " + documentId + ". A takeoff is queued when it is approved."));
    }

    private List<HistoryEntry> history(SyncJob job) {
        return json.readValue(job.getHistoryJson(), new TypeReference<List<HistoryEntry>>() { });
    }

    private void note(SyncJob job, String event) {
        List<HistoryEntry> history = new ArrayList<>(history(job));
        history.add(new HistoryEntry(clock.instant(), event));
        job.setHistoryJson(json.writeValueAsString(history));
    }

    private SyncViews.Job view(SyncJob job) {
        return new SyncViews.Job(job.getDocumentId(), job.getProjectName(), job.getApprovedBy(), job.getStatus(),
                job.getLineCount(), job.getAttempts(), job.getStatus() == SyncStatus.PENDING ? job.getNextAttemptAt() : null,
                job.getEstimateId(), job.getLastError(), job.getIdempotencyKey(), history(job), job.getCreatedAt(),
                job.getUpdatedAt(), job.getCorrelationId());
    }
}
