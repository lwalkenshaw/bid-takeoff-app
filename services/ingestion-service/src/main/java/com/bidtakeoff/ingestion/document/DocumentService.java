package com.bidtakeoff.ingestion.document;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.bidtakeoff.ingestion.IngestionProperties;
import com.bidtakeoff.ingestion.pdf.PdfReader;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final DocumentRepository documents;
    private final DocumentPageRepository pages;
    private final DocumentProcessor processor;
    private final PdfReader reader;
    private final IngestionProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public DocumentService(DocumentRepository documents, DocumentPageRepository pages, DocumentProcessor processor,
            PdfReader reader, IngestionProperties properties, TransactionTemplate transaction, Clock clock) {
        this.transaction = transaction;
        this.documents = documents;
        this.pages = pages;
        this.processor = processor;
        this.reader = reader;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Stores the upload and starts reading it in the background. The id comes from the file's
     * hash, so uploading the same file again returns the existing document and does no new work.
     */
    public DocumentViews.Summary upload(String filename, byte[] content, String uploadedBy) {
        if (content.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file is empty");
        }
        if (!startsWithPdfMagic(content)) {
            // Checked on the bytes, not the file name or the content type the client claims.
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF files are supported");
        }
        String sha256 = sha256(content);
        Optional<Document> existing = documents.findBySha256(sha256);
        if (existing.isPresent()) {
            Document document = existing.get();
            if (document.getStatus() == DocumentStatus.FAILED) {
                // Uploading a failed file again is how a person says "try again".
                document.restart(clock.instant());
                documents.saveAndFlush(document);
                processor.process(document.getId(), pdfPath(document.getId()));
            }
            return DocumentViews.Summary.of(document);
        }

        String id = "doc_" + sha256.substring(0, 10);
        Path pdf = pdfPath(id);
        try {
            Files.createDirectories(pdf.getParent());
            Files.write(pdf, content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the upload", e);
        }
        Document document;
        try {
            document = documents.saveAndFlush(new Document(id, safeName(filename), sha256, clock.instant(), uploadedBy));
        } catch (DataIntegrityViolationException e) {
            // Two uploads of the same file raced; the other one won and is already being read.
            return DocumentViews.Summary.of(documents.findBySha256(sha256).orElseThrow(() -> e));
        }
        processor.process(id, pdf);
        return DocumentViews.Summary.of(document);
    }

    /**
     * Picks up documents orphaned by a restart: reading runs in this process's memory, so a
     * document that was being read when the service stopped would otherwise stay INGESTING forever.
     */
    @Scheduled(fixedDelayString = "${app.ingestion.recovery-ms:60000}")
    public int recoverStale() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.staleAfter());
        int recovered = 0;
        for (String id : documents.findStaleIds(cutoff)) {
            Integer claimed = transaction.execute(status -> documents.claimStale(id, cutoff, now));
            if (claimed != null && claimed == 1) {
                log.warn("{} was still being read after {}; reading it again", id, properties.staleAfter());
                processor.process(id, pdfPath(id));
                recovered++;
            }
        }
        return recovered;
    }

    public List<DocumentViews.Summary> list() {
        return documents.findAllByOrderByUploadedAtDesc().stream().map(DocumentViews.Summary::of).toList();
    }

    public DocumentViews.Detail get(String id) {
        Document document = find(id);
        return DocumentViews.Detail.of(document,
                pages.findByDocumentIdOrderByPageNumber(id).stream().map(DocumentPage::toPageText).toList());
    }

    public Path pdf(String id) {
        find(id);
        return pdfPath(id);
    }

    public Path pageImage(String id, int page) {
        Document document = find(id);
        if (page < 1 || page > document.getPageCount()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Page " + page + " not found");
        }
        return reader.renderPage(pdfPath(id), id, page, properties.pageCacheDir());
    }

    private Document find(String id) {
        return documents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document " + id + " not found"));
    }

    /** The id is derived from a hash, never from user input, so this path cannot leave the uploads folder. */
    private Path pdfPath(String id) {
        return properties.uploadsDir().resolve(id + ".pdf");
    }

    /** Keeps only the last path segment: a client can send any string as the file name. */
    private static String safeName(String filename) {
        String name = filename == null ? "" : filename.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        if (name.isEmpty()) {
            name = "document.pdf";
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static boolean startsWithPdfMagic(byte[] content) {
        if (content.length < PDF_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (content[i] != PDF_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
