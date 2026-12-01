package com.bidtakeoff.ingestion.document;

import java.util.List;

import com.bidtakeoff.ingestion.pdf.PageText;

/**
 * Announces that a document's pages have been read. It carries the page text itself, so the
 * services that react (extraction, search) need nothing more from this one: no call back, and no
 * service-to-service credentials.
 */
public record DocumentIngested(String documentId, String filename, String sha256, List<PageText> pages) {

    public static final String TYPE = com.bidtakeoff.messaging.Events.DOCUMENT_INGESTED;
}
