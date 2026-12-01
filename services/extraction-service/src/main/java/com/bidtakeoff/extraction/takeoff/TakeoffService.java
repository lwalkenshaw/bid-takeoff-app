package com.bidtakeoff.extraction.takeoff;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.bidtakeoff.extraction.Json;
import com.bidtakeoff.extraction.ReviewProperties;
import com.bidtakeoff.extraction.validate.TakeoffValidator;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;
import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.ItemEdit;
import com.bidtakeoff.extraction.model.ItemStatus;
import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.Events;
import com.bidtakeoff.messaging.OutboxEvent;
import com.bidtakeoff.messaging.OutboxRepository;
import com.bidtakeoff.messaging.ProcessedEvent;
import com.bidtakeoff.messaging.ProcessedEventRepository;
import com.bidtakeoff.messaging.TakeoffApprovedPayload;

@Service
public class TakeoffService {

    private final TakeoffRepository takeoffs;
    private final TakeoffItemRepository items;
    private final ProcessedEventRepository processed;
    private final OutboxRepository outbox;
    private final Json json;
    private final Clock clock;
    private final ReviewProperties review;

    static final String STALE = "This takeoff was changed by someone else since you loaded it. Reload to see the change, then decide again.";

    public TakeoffService(TakeoffRepository takeoffs, TakeoffItemRepository items, ProcessedEventRepository processed,
            OutboxRepository outbox, Json json, Clock clock, ReviewProperties review) {
        this.review = review;
        this.takeoffs = takeoffs;
        this.items = items;
        this.processed = processed;
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    public enum Accepted {
        /** A takeoff was created and should now be extracted. */
        NEW,
        /** This event was already handled: delivery is at-least-once, so it can arrive twice. */
        DUPLICATE_EVENT,
        /**
         * A different event about a document that already has a takeoff. It must not be extracted
         * again on its own: that would replace items a person may already have reviewed.
         */
        TAKEOFF_EXISTS
    }

    /** Records a newly ingested document, and says whether it now needs extracting. */
    @Transactional
    public Accepted accept(UUID eventId, DocumentIngestedPayload document) {
        if (processed.existsById(eventId)) {
            return Accepted.DUPLICATE_EVENT;
        }
        processed.save(new ProcessedEvent(eventId, clock.instant()));
        if (takeoffs.existsById(document.documentId())) {
            return Accepted.TAKEOFF_EXISTS;
        }
        takeoffs.save(new Takeoff(document.documentId(), document.filename(), document.sha256(),
                json.write(document.pages()), clock.instant()));
        return Accepted.NEW;
    }

    @Transactional(readOnly = true)
    public TakeoffViews.Detail get(String documentId) {
        Takeoff takeoff = find(documentId);
        List<TakeoffViews.Item> views = items.findByDocumentIdOrderByPosition(documentId).stream().map(this::view).toList();
        TakeoffViews.Run run = takeoff.getExtractedAt() == null ? null
                : new TakeoffViews.Run(takeoff.getProvider(), takeoff.getModel(), takeoff.getPromptVersion(),
                        takeoff.getExtractedAt(), takeoff.getDurationMs(), json.strings(takeoff.getNotesJson()),
                        json.rejected(takeoff.getRejectedJson()));
        return new TakeoffViews.Detail(takeoff.getDocumentId(), takeoff.getFilename(), takeoff.getStatus(),
                takeoff.getError(), run, views, takeoff.getVersion());
    }

    /** Marks a takeoff for re-extraction. The caller then starts the run. */
    @Transactional
    public void prepareReextract(String documentId) {
        Takeoff takeoff = find(documentId);
        if (takeoff.getStatus() == TakeoffStatus.EXTRACTING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Extraction is already running");
        }
        if (takeoff.getStatus() == TakeoffStatus.APPROVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The takeoff has already been approved and sent on");
        }
        takeoff.extracting(clock.instant());
    }

    @Transactional
    public void updateItem(String documentId, String itemId, Map<String, Object> body, String by) {
        Takeoff takeoff = find(documentId);
        assertEditable(takeoff);
        TakeoffItemEntity item = item(documentId, itemId);
        Map<String, Object> patch = new LinkedHashMap<>(body == null ? Map.of() : body);
        assertVersion(item, patch.remove("expectedVersion"));
        String note = patch.remove("note") instanceof String s && !s.isBlank() ? s : null;
        List<String> problems = ItemPatch.validate(patch);
        if (!problems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join("; ", problems));
        }

        List<ItemEdit> edits = new ArrayList<>(json.edits(item.getEditsJson()));
        patch.forEach((field, value) -> {
            Object before = current(item, field);
            if (Objects.equals(before, value)) {
                return;
            }
            // The model's value is kept in the edit, so the record always shows what was changed and why.
            edits.add(new ItemEdit(clock.instant(), by, field, before, value, note));
            apply(item, field, value);
        });
        item.setEditsJson(json.write(edits));

        // A correction is held to the same standard as the model: the source checks run again on
        // the new values. Fixing a quantity so that it matches the quote clears the block; changing
        // an unrelated field, or changing the quantity to another number that is not there, does not.
        Page page = json.pages(takeoff.getPagesJson()).stream().filter(p -> p.page() == item.getSourcePage()).findFirst()
                .orElseThrow(() -> new IllegalStateException("Page " + item.getSourcePage() + " of " + documentId + " is missing"));
        TakeoffValidator.Options options = new TakeoffValidator.Options(review.ocrLowConfidence(), review.modelLowConfidence(), 0.9, 0.7);
        List<Flag> flags = TakeoffValidator.recheck(item.toExtracted(), page, options, json.flags(item.getFlagsJson()));
        item.setFlagsJson(json.write(flags));
        // Whatever it was before, an edited item is decided again by a person.
        item.setStatus(flags.isEmpty() ? ItemStatus.READY : ItemStatus.NEEDS_REVIEW);
        takeoff.touch(clock.instant());
    }

    /**
     * An item with a blocking flag (quote not found, quantity not in the quote) can only be
     * approved with a written reason. Editing it is not enough on its own: an edit that really
     * fixes the problem clears the flag (see updateItem), and one that does not changes nothing here.
     */
    @Transactional
    public void approveItem(String documentId, String itemId, String note, Object expectedVersion, String by) {
        Takeoff takeoff = find(documentId);
        assertEditable(takeoff);
        TakeoffItemEntity item = item(documentId, itemId);
        assertVersion(item, expectedVersion);
        takeoff.touch(clock.instant());
        List<ItemEdit> edits = new ArrayList<>(json.edits(item.getEditsJson()));
        List<Flag> blocking = json.flags(item.getFlagsJson()).stream().filter(Flag::blocking).toList();
        boolean hasNote = note != null && !note.isBlank();
        if (!blocking.isEmpty() && !hasNote) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Item has unresolved issues ("
                    + blocking.stream().map(flag -> flag.code().name()).collect(Collectors.joining(", "))
                    + "). Correct it so the checks pass, or add a note saying why it is right.");
        }
        if (hasNote) {
            edits.add(new ItemEdit(clock.instant(), by, "status", item.getStatus(), ItemStatus.APPROVED, note));
            item.setEditsJson(json.write(edits));
        }
        item.setStatus(ItemStatus.APPROVED);
    }

    @Transactional
    public void rejectItem(String documentId, String itemId, String note, Object expectedVersion, String by) {
        Takeoff takeoff = find(documentId);
        assertEditable(takeoff);
        TakeoffItemEntity item = item(documentId, itemId);
        assertVersion(item, expectedVersion);
        takeoff.touch(clock.instant());
        List<ItemEdit> edits = new ArrayList<>(json.edits(item.getEditsJson()));
        edits.add(new ItemEdit(clock.instant(), by, "status", item.getStatus(), ItemStatus.REJECTED,
                note == null || note.isBlank() ? null : note));
        item.setEditsJson(json.write(edits));
        item.setStatus(ItemStatus.REJECTED);
    }

    /**
     * Approves the whole takeoff and announces it. The event goes to the outbox in this same
     * transaction, so a takeoff is approved if and only if its posting has been requested.
     */
    @Transactional
    public void approveTakeoff(String documentId, Object expectedVersion, String by) {
        Takeoff takeoff = find(documentId);
        assertEditable(takeoff);
        if (expectedVersion instanceof Number expected && expected.longValue() != takeoff.getVersion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, STALE);
        }
        List<TakeoffItemEntity> all = items.findByDocumentIdOrderByPosition(documentId);
        long open = all.stream().filter(i -> i.getStatus() != ItemStatus.APPROVED && i.getStatus() != ItemStatus.REJECTED).count();
        if (open > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, open + " item(s) still need a decision");
        }
        List<TakeoffItemEntity> baseBid = all.stream()
                .filter(i -> i.getStatus() == ItemStatus.APPROVED && !i.isAlternate()).toList();
        if (baseBid.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No approved base-bid items to send");
        }
        List<TakeoffApprovedPayload.Line> lines = new ArrayList<>();
        for (TakeoffItemEntity item : baseBid) {
            String memo = Stream.of(item.getItemRef(), item.getMaterial().replace('_', ' '),
                    item.getGauge() == null ? null : item.getGauge() + " ga", item.getFinish())
                    .filter(Objects::nonNull).collect(Collectors.joining(" | "));
            lines.add(new TakeoffApprovedPayload.Line(lines.size() + 1, item.getSpecSection(), item.getDescription(),
                    item.getQuantity(), item.getUnit(), memo));
        }
        TakeoffApprovedPayload payload = new TakeoffApprovedPayload(documentId,
                takeoff.getFilename().replaceFirst("(?i)\\.pdf$", ""), by, lines);
        takeoff.approved();
        outbox.save(new OutboxEvent(Events.TAKEOFF_APPROVED, json.write(payload), clock.instant()));
    }

    private Takeoff find(String documentId) {
        return takeoffs.findById(documentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "No takeoff for document " + documentId));
    }

    private TakeoffItemEntity item(String documentId, String itemId) {
        return items.findById(itemId).filter(i -> i.getDocumentId().equals(documentId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item " + itemId + " not found"));
    }

    /**
     * The client says which version of the item it was looking at. If the item has changed since,
     * the change is refused: the reviewer decided on values that are no longer there.
     */
    private static void assertVersion(TakeoffItemEntity item, Object expectedVersion) {
        if (expectedVersion instanceof Number expected && expected.longValue() != item.getVersion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, STALE);
        }
    }

    private static void assertEditable(Takeoff takeoff) {
        if (takeoff.getStatus() != TakeoffStatus.REVIEW) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The takeoff is " + takeoff.getStatus().name().toLowerCase()
                    + "; items can only be changed during review");
        }
    }

    private static Object current(TakeoffItemEntity item, String field) {
        return switch (field) {
            case "specSection" -> item.getSpecSection();
            case "description" -> item.getDescription();
            case "material" -> item.getMaterial();
            case "gauge" -> item.getGauge();
            case "finish" -> item.getFinish();
            case "quantity" -> item.getQuantity();
            case "unit" -> item.getUnit();
            case "isAlternate" -> item.isAlternate();
            default -> throw new IllegalArgumentException(field);
        };
    }

    private static void apply(TakeoffItemEntity item, String field, Object value) {
        switch (field) {
            case "specSection" -> item.setSpecSection((String) value);
            case "description" -> item.setDescription((String) value);
            case "material" -> item.setMaterial((String) value);
            case "gauge" -> item.setGauge((Integer) value);
            case "finish" -> item.setFinish((String) value);
            case "quantity" -> item.setQuantity((Double) value);
            case "unit" -> item.setUnit((String) value);
            case "isAlternate" -> item.setAlternate((Boolean) value);
            default -> throw new IllegalArgumentException(field);
        }
    }

    private TakeoffViews.Item view(TakeoffItemEntity item) {
        return new TakeoffViews.Item(item.getId(), item.getItemRef(), item.getSpecSection(), item.getDescription(),
                item.getMaterial(), item.getGauge(), item.getFinish(), item.getQuantity(), item.getUnit(), item.isAlternate(),
                new TakeoffViews.Source(item.getSourcePage(), item.getSourceQuote()), item.getModelConfidence(),
                json.flags(item.getFlagsJson()), item.getStatus(), json.edits(item.getEditsJson()), item.getVersion());
    }
}
