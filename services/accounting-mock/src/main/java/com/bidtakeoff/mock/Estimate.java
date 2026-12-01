package com.bidtakeoff.mock;

import java.time.Instant;

/** An estimate the mock has committed. */
public final class Estimate {

    private final String estimateId;
    private final String externalId;
    private final String payloadHash;
    private final int lineCount;
    private final Instant createdAt = Instant.now();
    private volatile String status = "accepted";

    Estimate(String estimateId, String externalId, String payloadHash, int lineCount) {
        this.estimateId = estimateId;
        this.externalId = externalId;
        this.payloadHash = payloadHash;
        this.lineCount = lineCount;
    }

    public String estimateId() {
        return estimateId;
    }

    public String externalId() {
        return externalId;
    }

    String payloadHash() {
        return payloadHash;
    }

    void markPosted() {
        status = "posted";
    }

    // Getters for the JSON list at GET /v1/estimates.
    public String getEstimateId() {
        return estimateId;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getStatus() {
        return status;
    }

    public int getLineCount() {
        return lineCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
