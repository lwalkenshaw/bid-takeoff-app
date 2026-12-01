package com.bidtakeoff.extraction.model;

/** Why an item needs a person's attention. Blocking flags stop approval until dealt with. */
public enum FlagCode {
    UNGROUNDED(true, "Quote not found in document"),
    QTY_NOT_IN_SOURCE(true, "Quantity not found in quoted text"),
    UNIT_NOT_IN_SOURCE(true, "Quantity not followed by its unit in quoted text"),
    QTY_OCR_AMBIGUOUS(false, "Quantity matched only after OCR correction"),
    LOW_OCR_CONFIDENCE(false, "Source page is a poor scan"),
    LOW_MODEL_CONFIDENCE(false, "Model was unsure"),
    POSSIBLE_DUPLICATE(false, "Looks like a duplicate of another item"),
    ALTERNATE(false, "Alternate, not in base bid");

    private final boolean blocking;
    private final String label;

    FlagCode(boolean blocking, String label) {
        this.blocking = blocking;
        this.label = label;
    }

    public boolean blocking() {
        return blocking;
    }

    public String label() {
        return label;
    }
}
