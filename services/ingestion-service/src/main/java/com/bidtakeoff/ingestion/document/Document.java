package com.bidtakeoff.ingestion.document;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "document")
public class Document {

    @Id
    private String id;

    @Column(nullable = false)
    private String filename;

    /** Hash of the file's bytes: uploading the same file twice gives the same document. */
    @Column(nullable = false, unique = true)
    private String sha256;

    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;

    @Column(name = "uploaded_by", nullable = false)
    private String uploadedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DocumentStatus status;

    @Column(columnDefinition = "text")
    private String error;

    @Column(name = "page_count", nullable = false)
    private int pageCount;

    @Column(name = "started_at")
    private Instant startedAt;

    protected Document() {
        // for JPA
    }

    public Document(String id, String filename, String sha256, Instant uploadedAt, String uploadedBy) {
        this.id = id;
        this.filename = filename;
        this.sha256 = sha256;
        this.uploadedAt = uploadedAt;
        this.uploadedBy = uploadedBy;
        this.status = DocumentStatus.INGESTING;
        this.startedAt = uploadedAt;
    }

    /** Reading starts over: after a failure the user retried, or after a restart orphaned it. */
    public void restart(Instant now) {
        this.status = DocumentStatus.INGESTING;
        this.error = null;
        this.startedAt = now;
    }

    public void markReady(int pages) {
        this.status = DocumentStatus.READY;
        this.pageCount = pages;
        this.error = null;
    }

    public void markFailed(String reason) {
        this.status = DocumentStatus.FAILED;
        this.error = reason;
    }

    public String getId() {
        return id;
    }

    public String getFilename() {
        return filename;
    }

    public String getSha256() {
        return sha256;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public String getUploadedBy() {
        return uploadedBy;
    }

    public DocumentStatus getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public int getPageCount() {
        return pageCount;
    }
}
