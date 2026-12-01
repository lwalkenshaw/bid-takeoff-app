package com.bidtakeoff.messaging;

import java.util.List;

/**
 * The body of a {@code document.ingested} event, as consumers read it. Ingestion writes the same
 * shape from its own types; this is the contract between them.
 */
public record DocumentIngestedPayload(String documentId, String filename, String sha256, List<Page> pages) {

    /**
     * @param method        TEXT for a page read from the PDF's text layer, OCR for a scanned page
     * @param ocrConfidence mean OCR word confidence 0 to 100, null for TEXT pages
     */
    public record Page(int page, String text, String method, Double ocrConfidence, Double rawOcrConfidence) {

        public boolean isOcr() {
            return "OCR".equalsIgnoreCase(method);
        }
    }
}
