package com.bidtakeoff.extraction.takeoff;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.bidtakeoff.extraction.Json;
import com.bidtakeoff.extraction.ReviewProperties;
import com.bidtakeoff.extraction.llm.ExtractionResponse;
import com.bidtakeoff.extraction.llm.TakeoffExtractor;
import com.bidtakeoff.extraction.llm.TakeoffPrompt;
import com.bidtakeoff.extraction.validate.TakeoffValidator;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

/** Asks the model, checks what comes back, and stores the items for review. */
@Component
public class ExtractionRunner {

    private static final Logger log = LoggerFactory.getLogger(ExtractionRunner.class);

    private final TakeoffRepository takeoffs;
    private final TakeoffItemRepository items;
    private final TakeoffExtractor extractor;
    private final TransactionTemplate transaction;
    private final Json json;
    private final Clock clock;
    private final ReviewProperties review;

    public ExtractionRunner(TakeoffRepository takeoffs, TakeoffItemRepository items, TakeoffExtractor extractor,
            TransactionTemplate transaction, Json json, Clock clock, ReviewProperties review) {
        this.takeoffs = takeoffs;
        this.items = items;
        this.extractor = extractor;
        this.transaction = transaction;
        this.json = json;
        this.clock = clock;
        this.review = review;
    }

    @Async
    public void runInBackground(String documentId) {
        run(documentId);
    }

    public void run(String documentId) {
        Takeoff snapshot = takeoffs.findById(documentId).orElseThrow();
        List<Page> pages = json.pages(snapshot.getPagesJson());
        long started = System.currentTimeMillis();
        try {
            // The model call is outside any transaction: it can take a while and needs no connection.
            ExtractionResponse response = extractor.extract(snapshot.getSha256(), pages);
            TakeoffValidator.Options options = new TakeoffValidator.Options(review.ocrLowConfidence(),
                    review.modelLowConfidence(), 0.9, 0.7);
            TakeoffValidator.Result result = TakeoffValidator.validate(response.items(), pages, options, documentId);

            transaction.executeWithoutResult(status -> {
                Takeoff takeoff = takeoffs.findById(documentId).orElseThrow();
                items.deleteByDocumentId(documentId);
                items.flush(); // deletes must reach the database before the inserts that reuse the ids
                List<TakeoffItemEntity> entities = new ArrayList<>();
                for (TakeoffValidator.ValidatedItem item : result.items()) {
                    entities.add(new TakeoffItemEntity(item.id(), documentId, entities.size() + 1, item.item(),
                            item.status(), json.write(item.flags())));
                }
                items.saveAll(entities);
                takeoff.extracted(extractor.name(), extractor.model(), TakeoffPrompt.VERSION, clock.instant(),
                        System.currentTimeMillis() - started, json.write(response.notes()), json.write(result.rejected()));
            });
            log.info("{}: {} item(s), {} rejected", documentId, result.items().size(), result.rejected().size());
        } catch (RuntimeException e) {
            log.error("{} failed: {}", documentId, e.getMessage());
            transaction.executeWithoutResult(status -> takeoffs.findById(documentId)
                    .ifPresent(takeoff -> takeoff.failed(e.getMessage())));
        }
    }
}
