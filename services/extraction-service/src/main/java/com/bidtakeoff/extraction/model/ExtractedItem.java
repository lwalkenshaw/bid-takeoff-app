package com.bidtakeoff.extraction.model;

import java.util.Set;

/** One line item as the model proposed it, after passing schema validation. */
public record ExtractedItem(String itemRef, String specSection, String description, String material, Integer gauge,
        String finish, double quantity, String unit, boolean isAlternate, int sourcePage, String sourceQuote,
        double modelConfidence) {

    public static final Set<String> UNITS = Set.of("SF", "LF", "EA", "SQ", "LS");
    public static final Set<String> MATERIALS = Set.of("aluminum", "galvalume_steel", "galvanized_steel",
            "stainless_steel", "copper", "zinc", "acm", "other");

    public ExtractedItem withAlternate(boolean alternate) {
        return new ExtractedItem(itemRef, specSection, description, material, gauge, finish, quantity, unit, alternate,
                sourcePage, sourceQuote, modelConfidence);
    }
}
