package com.bidtakeoff.ingestion.document;

import com.bidtakeoff.ingestion.pdf.PageText;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "document_page")
public class DocumentPage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_id", nullable = false)
    private String documentId;

    @Column(name = "page_number", nullable = false)
    private int pageNumber;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PageText.Method method;

    @Column(name = "ocr_confidence")
    private Double ocrConfidence;

    @Column(name = "raw_ocr_confidence")
    private Double rawOcrConfidence;

    protected DocumentPage() {
        // for JPA
    }

    public DocumentPage(String documentId, PageText page) {
        this.documentId = documentId;
        this.pageNumber = page.page();
        this.text = page.text();
        this.method = page.method();
        this.ocrConfidence = page.ocrConfidence();
        this.rawOcrConfidence = page.rawOcrConfidence();
    }

    public PageText toPageText() {
        return new PageText(pageNumber, text, method, ocrConfidence, rawOcrConfidence);
    }

    public String getDocumentId() {
        return documentId;
    }

    public int getPageNumber() {
        return pageNumber;
    }
}
