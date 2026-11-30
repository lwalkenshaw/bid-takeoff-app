package com.bidtakeoff.ingestion.document;

import java.time.Instant;
import java.util.List;

import com.bidtakeoff.ingestion.pdf.PageText;

/** What the API returns. Entities never leave the service. */
public final class DocumentViews {

    private DocumentViews() {
    }

    public record Summary(String id, String filename, Instant uploadedAt, String uploadedBy, DocumentStatus status,
            String error, int pageCount) {

        static Summary of(Document d) {
            return new Summary(d.getId(), d.getFilename(), d.getUploadedAt(), d.getUploadedBy(), d.getStatus(),
                    d.getError(), d.getPageCount());
        }
    }

    public record Detail(String id, String filename, String sha256, Instant uploadedAt, String uploadedBy,
            DocumentStatus status, String error, List<PageText> pages) {

        static Detail of(Document d, List<PageText> pages) {
            return new Detail(d.getId(), d.getFilename(), d.getSha256(), d.getUploadedAt(), d.getUploadedBy(),
                    d.getStatus(), d.getError(), pages);
        }
    }
}
