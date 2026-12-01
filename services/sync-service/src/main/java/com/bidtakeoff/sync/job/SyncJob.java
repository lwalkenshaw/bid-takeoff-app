package com.bidtakeoff.sync.job;

import java.time.Instant;

import com.bidtakeoff.common.trace.RequestId;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One approved takeoff on its way into accounting. The retry schedule is this row, so it survives a restart. */
@Entity
@Table(name = "sync_job")
public class SyncJob {

    @Id
    @Column(name = "document_id")
    private String documentId;

    @Column(name = "project_name", nullable = false)
    private String projectName;

    @Column(name = "approved_by")
    private String approvedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SyncStatus status;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "payload_json", nullable = false, columnDefinition = "text")
    private String payloadJson;

    @Column(name = "line_count", nullable = false)
    private int lineCount;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "estimate_id")
    private String estimateId;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "history_json", nullable = false, columnDefinition = "text")
    private String historyJson = "[]";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "correlation_id")
    private String correlationId;

    protected SyncJob() {
        // for JPA
    }

    public SyncJob(String documentId, String projectName, String approvedBy, String payloadJson, int lineCount, Instant now) {
        this.documentId = documentId;
        this.projectName = projectName;
        this.approvedBy = approvedBy;
        this.payloadJson = payloadJson;
        this.lineCount = lineCount;
        // One key per document, for the life of the job: every attempt and every manual retry reuses it.
        this.idempotencyKey = "takeoff-" + documentId;
        this.status = SyncStatus.PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
        // The approval's request id, as it arrived with the event.
        this.correlationId = RequestId.current();
    }

    public String getCorrelationId() {
        return correlationId;
    }

    /** Takes the job for one attempt. Until the lease runs out, no other worker will pick it up. */
    public int claim(Instant now, Instant leaseUntil) {
        attempts++;
        nextAttemptAt = leaseUntil;
        updatedAt = now;
        return attempts;
    }

    public void accepted(String estimateId, Instant now) {
        this.estimateId = estimateId;
        this.lastError = null;
        this.nextAttemptAt = null;
        // The webhook can overtake the response; never step back from POSTED.
        if (status != SyncStatus.POSTED) {
            status = SyncStatus.ACCEPTED;
        }
        updatedAt = now;
    }

    public void retryAt(Instant when, String error, Instant now) {
        nextAttemptAt = when;
        lastError = error;
        updatedAt = now;
    }

    public void failed(String error, Instant now) {
        status = SyncStatus.FAILED;
        lastError = error;
        nextAttemptAt = null;
        updatedAt = now;
    }

    public void posted(String estimateId, Instant now) {
        status = SyncStatus.POSTED;
        this.estimateId = estimateId;
        lastError = null;
        nextAttemptAt = null;
        updatedAt = now;
    }

    /** A person asked for another go after a failure. The attempt count starts again; the key does not change. */
    public void retryNow(Instant now) {
        status = SyncStatus.PENDING;
        attempts = 0;
        nextAttemptAt = now;
        updatedAt = now;
    }

    public String getDocumentId() {
        return documentId;
    }

    public String getProjectName() {
        return projectName;
    }

    public String getApprovedBy() {
        return approvedBy;
    }

    public SyncStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public int getLineCount() {
        return lineCount;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getEstimateId() {
        return estimateId;
    }

    public String getLastError() {
        return lastError;
    }

    public String getHistoryJson() {
        return historyJson;
    }

    public void setHistoryJson(String historyJson) {
        this.historyJson = historyJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
