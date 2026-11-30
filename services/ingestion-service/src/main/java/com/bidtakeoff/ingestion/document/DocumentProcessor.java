package com.bidtakeoff.ingestion.document;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.bidtakeoff.ingestion.outbox.OutboxEvent;
import com.bidtakeoff.ingestion.outbox.OutboxRepository;
import com.bidtakeoff.ingestion.pdf.PageText;
import com.bidtakeoff.ingestion.pdf.PdfReader;

import tools.jackson.databind.json.JsonMapper;

/** Reads a stored PDF in the background, so the upload request returns at once. */
@Component
public class DocumentProcessor {

    private static final Logger log = LoggerFactory.getLogger(DocumentProcessor.class);

    private final DocumentRepository documents;
    private final DocumentPageRepository pages;
    private final OutboxRepository outbox;
    private final PdfReader reader;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final Clock clock;

    public DocumentProcessor(DocumentRepository documents, DocumentPageRepository pages, OutboxRepository outbox,
            PdfReader reader, TransactionTemplate transaction, JsonMapper json, Clock clock) {
        this.documents = documents;
        this.pages = pages;
        this.outbox = outbox;
        this.reader = reader;
        this.transaction = transaction;
        this.json = json;
        this.clock = clock;
    }

    @Async
    public void process(String documentId, Path pdf) {
        try {
            // OCR can take a while, so it runs outside any transaction: no connection is held open.
            List<PageText> read = reader.readPages(pdf);
            transaction.executeWithoutResult(status -> {
                Document document = documents.findById(documentId).orElseThrow();
                pages.deleteByDocumentId(documentId);
                pages.flush(); // deletes must reach the database before the inserts that reuse page numbers
                pages.saveAll(read.stream().map(page -> new DocumentPage(documentId, page)).toList());
                document.markReady(read.size());
                // Same transaction as the status change: the event exists if and only if the
                // document is READY. OutboxPublisher sends it.
                DocumentIngested event = new DocumentIngested(documentId, document.getFilename(), document.getSha256(), read);
                outbox.save(new OutboxEvent(DocumentIngested.TYPE, json.writeValueAsString(event), clock.instant()));
            });
            log.info("{}: {} page(s) read", documentId, read.size());
        } catch (RuntimeException e) {
            log.error("{} failed: {}", documentId, e.getMessage());
            transaction.executeWithoutResult(status -> documents.findById(documentId)
                    .ifPresent(document -> document.markFailed(e.getMessage())));
        }
    }
}
