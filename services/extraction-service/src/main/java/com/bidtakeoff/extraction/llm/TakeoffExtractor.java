package com.bidtakeoff.extraction.llm;

import java.util.List;

import com.bidtakeoff.messaging.DocumentIngestedPayload.Page;

/** Asks a model for the takeoff line items in a document. Live, recorded and replayed versions exist. */
public interface TakeoffExtractor {

    /** For example "anthropic", "replay:fixtures" or "record:anthropic". Stored with every run. */
    String name();

    String model();

    ExtractionResponse extract(String documentSha256, List<Page> pages);
}
