package com.bidtakeoff.ingestion.document;

public enum DocumentStatus {
    /** Stored; pages are being read. */
    INGESTING,
    /** Every page has text and the document has been announced to the other services. */
    READY,
    /** Reading failed; the reason is on the document. */
    FAILED
}
