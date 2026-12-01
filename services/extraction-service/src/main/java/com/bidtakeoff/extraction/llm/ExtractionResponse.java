package com.bidtakeoff.extraction.llm;

import java.util.List;

/**
 * What the model returned. Items stay untyped here on purpose: each one is validated separately,
 * so a single malformed item is rejected without losing the rest.
 */
public record ExtractionResponse(List<Object> items, List<String> notes) {

    public ExtractionResponse {
        items = items == null ? List.of() : items;
        notes = notes == null ? List.of() : notes;
    }
}
