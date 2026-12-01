package com.bidtakeoff.extraction.takeoff;

import java.time.Instant;
import java.util.List;

import com.bidtakeoff.extraction.model.Flag;
import com.bidtakeoff.extraction.model.ItemEdit;
import com.bidtakeoff.extraction.model.ItemStatus;
import com.bidtakeoff.extraction.model.RejectedItem;

/** What the API returns. Entities never leave the service. */
public final class TakeoffViews {

    private TakeoffViews() {
    }

    public record Source(int page, String quote) {
    }

    public record Item(String id, String itemRef, String specSection, String description, String material, Integer gauge,
            String finish, double quantity, String unit, boolean isAlternate, Source source, double modelConfidence,
            List<Flag> flags, ItemStatus status, List<ItemEdit> edits, long version) {
    }

    public record Run(String provider, String model, String promptVersion, Instant extractedAt, Long durationMs,
            List<String> notes, List<RejectedItem> rejected) {
    }

    /** @param version send back as expectedVersion with a change, so a change made from a stale view is refused */
    public record Detail(String documentId, String filename, TakeoffStatus status, String error, Run extraction,
            List<Item> items, long version) {
    }
}
