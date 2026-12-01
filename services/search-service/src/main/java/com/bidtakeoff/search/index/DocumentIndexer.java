package com.bidtakeoff.search.index;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.ProcessedEvent;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.search.embed.Embedder;
import com.bidtakeoff.search.passage.Chunker;
import com.bidtakeoff.search.passage.Passage;
import com.bidtakeoff.search.store.PassageStore;

/** Makes a newly ingested document searchable: passages first, then their vectors. */
@Service
public class DocumentIndexer {

    private static final Logger log = LoggerFactory.getLogger(DocumentIndexer.class);

    private final PassageStore store;
    private final ProcessedEventRepository processed;
    private final Optional<Embedder> embedder;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public DocumentIndexer(PassageStore store, ProcessedEventRepository processed, Optional<Embedder> embedder,
            TransactionTemplate transaction, Clock clock) {
        this.store = store;
        this.processed = processed;
        this.embedder = embedder;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Returns false when the event was already handled (delivery is at-least-once). */
    public boolean index(UUID eventId, DocumentIngestedPayload document) {
        List<Passage> passages = Chunker.chunk(document.documentId(), document.filename(), document.pages());
        Boolean stored = transaction.execute(status -> {
            if (processed.existsById(eventId)) {
                return false;
            }
            processed.save(new ProcessedEvent(eventId, clock.instant()));
            store.replaceDocument(document.documentId(), document.filename(), document.sha256(), passages, clock.instant());
            return true;
        });
        if (!Boolean.TRUE.equals(stored)) {
            return false;
        }
        // Passages are committed before embedding starts: keyword search works from this point on,
        // and a failure below costs the document its vectors, never its text.
        embed(document.documentId(), passages);
        return true;
    }

    /**
     * Gives vectors to passages that have none: documents indexed while the embedding model was
     * unavailable, or whose embedding was cut short by a restart. Until this succeeds they are
     * found by keyword only.
     */
    @Scheduled(fixedDelayString = "${app.embeddings.recovery-ms:60000}")
    public int embedMissing() {
        if (embedder.isEmpty()) {
            return 0;
        }
        int repaired = 0;
        for (String documentId : store.documentsMissingVectors(embedder.get().model())) {
            if (embed(documentId, store.unembedded(documentId, embedder.get().model()))) {
                repaired++;
            }
        }
        return repaired;
    }

    private boolean embed(String documentId, List<Passage> passages) {
        if (embedder.isEmpty() || passages.isEmpty()) {
            return false;
        }
        try {
            List<float[]> vectors = embedder.get().embed(passages.stream().map(Passage::text).toList());
            Map<String, float[]> byId = new LinkedHashMap<>();
            for (int i = 0; i < passages.size(); i++) {
                byId.put(passages.get(i).id(), vectors.get(i));
            }
            store.saveEmbeddings(embedder.get().model(), byId);
            store.saveEmbeddingError(documentId, null);
            log.info("{}: {} passage(s) indexed with {} vectors", documentId, passages.size(), embedder.get().model());
        } catch (RuntimeException e) {
            log.warn("{}: indexed for keyword search only, embedding failed: {}", documentId, e.getMessage());
            store.saveEmbeddingError(documentId, e.getMessage());
            return false;
        }
        return true;
    }
}
