package com.bidtakeoff.extraction.model;

import java.time.Instant;

/** One change by a person: what the model said, what it became, who changed it and why. */
public record ItemEdit(Instant at, String by, String field, Object from, Object to, String note) {
}
