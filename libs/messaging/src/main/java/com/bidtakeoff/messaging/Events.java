package com.bidtakeoff.messaging;

/** Names shared by every service: the exchange, the event types (also the routing keys) and the queues. */
public final class Events {

    public static final String EXCHANGE = "bta.events";

    /** A document's pages have been read. Published by ingestion; carries the page text. */
    public static final String DOCUMENT_INGESTED = "document.ingested";
    /** An estimator approved a takeoff. Published by extraction; carries the lines to post. */
    public static final String TAKEOFF_APPROVED = "takeoff.approved";

    public static final String EXTRACTION_DOCUMENT_INGESTED_QUEUE = "extraction.document-ingested";
    public static final String SEARCH_DOCUMENT_INGESTED_QUEUE = "search.document-ingested";
    public static final String SYNC_TAKEOFF_APPROVED_QUEUE = "sync.takeoff-approved";

    /** Where a message goes when a consumer gives up on it, so it can be inspected and replayed. */
    public static final String DEAD_LETTER_EXCHANGE = "bta.events.dlx";
    public static final String DEAD_LETTER_SUFFIX = ".dlq";

    private Events() {
    }
}
