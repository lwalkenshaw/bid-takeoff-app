package com.bidtakeoff.extraction.takeoff;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "takeoff")
public class Takeoff {

    @Id
    @Column(name = "document_id")
    private String documentId;

    @Column(nullable = false)
    private String filename;

    @Column(nullable = false)
    private String sha256;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TakeoffStatus status;

    @Column(columnDefinition = "text")
    private String error;

    private String provider;

    private String model;

    @Column(name = "prompt_version")
    private String promptVersion;

    @Column(name = "extracted_at")
    private Instant extractedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "notes_json", nullable = false, columnDefinition = "text")
    private String notesJson = "[]";

    @Column(name = "rejected_json", nullable = false, columnDefinition = "text")
    private String rejectedJson = "[]";

    @Column(name = "pages_json", nullable = false, columnDefinition = "text")
    private String pagesJson;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    /** Bumped on every change. A transaction that read an older version fails instead of overwriting. */
    @Version
    private Long version;

    protected Takeoff() {
        // for JPA
    }

    public Takeoff(String documentId, String filename, String sha256, String pagesJson, Instant now) {
        this.startedAt = now;
        this.documentId = documentId;
        this.filename = filename;
        this.sha256 = sha256;
        this.pagesJson = pagesJson;
        this.status = TakeoffStatus.EXTRACTING;
    }

    public void extracted(String provider, String model, String promptVersion, Instant at, long durationMs,
            String notesJson, String rejectedJson) {
        this.status = TakeoffStatus.REVIEW;
        this.error = null;
        this.provider = provider;
        this.model = model;
        this.promptVersion = promptVersion;
        this.extractedAt = at;
        this.durationMs = durationMs;
        this.notesJson = notesJson;
        this.rejectedJson = rejectedJson;
    }

    public void failed(String reason) {
        this.status = TakeoffStatus.FAILED;
        this.error = reason;
    }

    public void extracting(Instant now) {
        this.status = TakeoffStatus.EXTRACTING;
        this.error = null;
        this.startedAt = now;
    }

    /**
     * Called by every change to one of this takeoff's items. It makes the takeoff row itself
     * change, so its version moves, and two overlapping changes to the same takeoff (two item
     * edits, or an edit racing the final approval) cannot both commit.
     */
    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    public void approved() {
        this.status = TakeoffStatus.APPROVED;
    }

    public String getDocumentId() {
        return documentId;
    }

    public String getFilename() {
        return filename;
    }

    public String getSha256() {
        return sha256;
    }

    public TakeoffStatus getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public String getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public Instant getExtractedAt() {
        return extractedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public String getNotesJson() {
        return notesJson;
    }

    public String getRejectedJson() {
        return rejectedJson;
    }

    public String getPagesJson() {
        return pagesJson;
    }
}
