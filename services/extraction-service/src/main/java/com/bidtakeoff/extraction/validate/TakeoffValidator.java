package com.bidtakeoff.extraction.validate;

import java.util.ArrayList;
import java.util.List;

import com.bidtakeoff.common.text.Grounding;
import com.bidtakeoff.common.text.Grounding.QuantityMatch;
import com.bidtakeoff.common.text.Grounding.UnitMatch;
import com.bidtakeoff.extraction.model.ExtractedItem;
import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.FlagCode;
import com.bidtakeoff.extraction.model.ItemStatus;
import com.bidtakeoff.extraction.model.RejectedItem;
import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

/**
 * Turns a raw model response into reviewable takeoff items.
 *
 * Schema failures are rejected per item, so one bad item never discards the rest. Every surviving
 * item is checked against its source page; anything the code cannot verify is flagged, and
 * blocking flags must be resolved by an estimator.
 */
public final class TakeoffValidator {

    /**
     * @param ocrLowConfidence       OCR confidence (0 to 100) below which items from that page are flagged
     * @param modelLowConfidence     model confidence (0 to 1) below which an item is flagged
     * @param textGroundingThreshold minimum quote support on pages with a real text layer
     * @param ocrGroundingThreshold  minimum quote support on OCR'd pages, where token noise is expected
     */
    public record Options(double ocrLowConfidence, double modelLowConfidence, double textGroundingThreshold,
            double ocrGroundingThreshold) {

        public static Options defaults() {
            return new Options(85, 0.7, 0.9, 0.7);
        }
    }

    public record ValidatedItem(String id, ExtractedItem item, List<Flag> flags, ItemStatus status) {
    }

    public record Result(List<ValidatedItem> items, List<RejectedItem> rejected) {
    }

    private TakeoffValidator() {
    }

    public static Result validate(List<?> rawItems, List<Page> pages, Options options, String idPrefix) {
        List<ValidatedItem> items = new ArrayList<>();
        List<RejectedItem> rejected = new ArrayList<>();

        for (Object raw : rawItems) {
            ItemParser.Parsed parsed = ItemParser.parse(raw);
            if (!parsed.ok()) {
                rejected.add(new RejectedItem(raw, parsed.problems()));
                continue;
            }
            ExtractedItem item = parsed.item();
            Page page = pages.stream().filter(p -> p.page() == item.sourcePage()).findFirst().orElse(null);
            if (page == null) {
                rejected.add(new RejectedItem(raw, List.of(
                        "source.page " + item.sourcePage() + " does not exist (document has " + pages.size() + ")")));
                continue;
            }

            List<Flag> flags = new ArrayList<>(sourceFlags(item, page, options));

            ExtractedItem checked = item;
            if (item.isAlternate()) {
                flags.add(Flag.of(FlagCode.ALTERNATE, "Marked as an alternate. It will be excluded from the base bid sync."));
            } else if (Grounding.mentionsAlternate(item.sourceQuote())) {
                // Deterministic override: the text says alternate even though the model did not.
                checked = item.withAlternate(true);
                flags.add(Flag.of(FlagCode.ALTERNATE, "Source text mentions an alternate; marked as alternate for review."));
            }

            String id = idPrefix + "-i" + (items.size() + 1);
            items.stream()
                    .filter(other -> other.item().specSection().equals(item.specSection())
                            && other.item().unit().equals(item.unit())
                            && other.item().quantity() == item.quantity()
                            && Grounding.jaccard(other.item().description(), item.description()) >= 0.6)
                    .findFirst()
                    .ifPresent(duplicate -> flags.add(Flag.of(FlagCode.POSSIBLE_DUPLICATE, "Matches item "
                            + (duplicate.item().itemRef() != null ? duplicate.item().itemRef() : duplicate.id()) + ".")));

            items.add(new ValidatedItem(id, checked, List.copyOf(flags),
                    flags.isEmpty() ? ItemStatus.READY : ItemStatus.NEEDS_REVIEW));
        }
        return new Result(items, rejected);
    }

    /**
     * The checks that depend only on an item and the page it cites: is the quote on the page, is
     * the quantity in the quote, is it followed by the unit. Run on the model's output, and run
     * again whenever a person edits an item, so a correction is held to the same standard.
     */
    public static List<Flag> sourceFlags(ExtractedItem item, Page page, Options options) {
        List<Flag> flags = new ArrayList<>();
        boolean isOcr = page.isOcr();
        String quantity = number(item.quantity());

        double support = Grounding.quoteSupport(item.sourceQuote(), page.text());
        if (support < (isOcr ? options.ocrGroundingThreshold() : options.textGroundingThreshold())) {
            flags.add(Flag.of(FlagCode.UNGROUNDED,
                    "Only " + Math.round(support * 100) + "% of the quoted text was found on page " + page.page() + "."));
        }

        QuantityMatch quantityMatch = Grounding.quantityInText(item.quantity(), item.sourceQuote(), isOcr);
        if (quantityMatch == QuantityMatch.MISSING) {
            flags.add(Flag.of(FlagCode.QTY_NOT_IN_SOURCE, "Quantity " + quantity + " does not appear in the quoted text."));
        } else {
            if (quantityMatch == QuantityMatch.OCR_AMBIGUOUS) {
                flags.add(Flag.of(FlagCode.QTY_OCR_AMBIGUOUS,
                        "Read " + quantity + " from a scanned number with an unclear separator."));
            }
            // The number is in the quote, but is it the quantity? It must be followed by the item's unit.
            UnitMatch unit = Grounding.unitAfterQuantity(item.quantity(), item.unit(), item.sourceQuote(), isOcr);
            if (unit.status() == UnitMatch.Status.OTHER_UNIT) {
                flags.add(Flag.of(FlagCode.UNIT_NOT_IN_SOURCE,
                        "The quote shows " + quantity + " " + unit.found() + ", not " + quantity + " " + item.unit() + "."));
            } else if (unit.status() == UnitMatch.Status.NO_UNIT) {
                flags.add(Flag.of(FlagCode.UNIT_NOT_IN_SOURCE, quantity + " is in the quote but not followed by "
                        + item.unit() + "; it may be another number in the row, such as a gauge or size."));
            }
        }

        if (isOcr && page.ocrConfidence() != null && page.ocrConfidence() < options.ocrLowConfidence()) {
            flags.add(Flag.of(FlagCode.LOW_OCR_CONFIDENCE,
                    "Page " + page.page() + " OCR confidence is " + number(page.ocrConfidence()) + "%."));
        }
        if (item.modelConfidence() < options.modelLowConfidence()) {
            flags.add(Flag.of(FlagCode.LOW_MODEL_CONFIDENCE,
                    "Model confidence " + Math.round(item.modelConfidence() * 100) + "%."));
        }
        return flags;
    }

    /**
     * Flags for an item a person has just edited. The source checks are run afresh on the new
     * values. The duplicate flag compares items with each other, so it is carried over as it was.
     */
    public static List<Flag> recheck(ExtractedItem edited, Page page, Options options, List<Flag> previous) {
        List<Flag> flags = new ArrayList<>(sourceFlags(edited, page, options));
        if (edited.isAlternate()) {
            flags.add(previous.stream().filter(flag -> flag.code() == FlagCode.ALTERNATE).findFirst()
                    .orElse(Flag.of(FlagCode.ALTERNATE, "Marked as an alternate. It will be excluded from the base bid sync.")));
        }
        previous.stream().filter(flag -> flag.code() == FlagCode.POSSIBLE_DUPLICATE).forEach(flags::add);
        return List.copyOf(flags);
    }

    /** 12450 rather than 12450.0, the way the document prints it. */
    public static String number(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? String.valueOf((long) value) : String.valueOf(value);
    }
}
