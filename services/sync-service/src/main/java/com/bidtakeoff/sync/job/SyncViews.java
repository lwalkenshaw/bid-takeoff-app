package com.bidtakeoff.sync.job;

import java.time.Instant;
import java.util.List;

public final class SyncViews {

    private SyncViews() {
    }

    public record HistoryEntry(Instant at, String event) {
    }

    public record Job(String documentId, String projectName, String approvedBy, SyncStatus status, int lineCount,
            int attempts, Instant nextAttemptAt, String estimateId, String lastError, String idempotencyKey,
            List<HistoryEntry> history, Instant createdAt, Instant updatedAt, String requestId) {
    }
}
