package com.bidtakeoff.sync.job;

/**
 * PENDING: waiting for its next attempt (the first, or a retry).
 * ACCEPTED: accounting has the estimate; waiting for the webhook that says it was posted.
 * POSTED: accounting confirmed posting, by signed webhook.
 * FAILED: gave up, or accounting refused it. A person can retry.
 */
public enum SyncStatus { PENDING, ACCEPTED, POSTED, FAILED }
