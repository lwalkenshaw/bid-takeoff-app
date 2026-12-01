package com.bidtakeoff.extraction.model;

import java.util.List;

/** Something the model returned that did not have the shape of an item. Never shown for approval. */
public record RejectedItem(Object raw, List<String> reasons) {
}
