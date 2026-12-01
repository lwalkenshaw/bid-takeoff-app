package com.bidtakeoff.sync.accounting;

import java.time.Duration;

/** What one attempt to post an estimate came to. */
public sealed interface AttemptResult {

    /** @param replayed true when accounting had already committed this estimate on an earlier attempt */
    record Accepted(String estimateId, boolean replayed) implements AttemptResult {
    }

    /** Worth trying again: 429, 5xx, or no response at all. @param retryAfter set when accounting said how long to wait */
    record Retryable(Integer status, String message, Duration retryAfter) implements AttemptResult {
    }

    /** Trying again cannot help: accounting refused the request itself. */
    record Fatal(Integer status, String message) implements AttemptResult {
    }
}
