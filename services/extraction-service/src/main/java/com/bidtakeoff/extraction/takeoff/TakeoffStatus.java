package com.bidtakeoff.extraction.takeoff;

public enum TakeoffStatus {
    /** The model has been asked; nothing to review yet. */
    EXTRACTING,
    /** Items are waiting for an estimator's decisions. */
    REVIEW,
    /** Every item is decided and the takeoff has been announced for posting to accounting. */
    APPROVED,
    /** Extraction failed; the reason is on the takeoff and it can be re-run. */
    FAILED
}
