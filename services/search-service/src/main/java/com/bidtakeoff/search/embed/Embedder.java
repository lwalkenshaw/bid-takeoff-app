package com.bidtakeoff.search.embed;

import java.util.List;

/** Turns text into vectors for search by meaning. */
public interface Embedder {

    /** Stored with every vector, so vectors from different models are never compared. */
    String model();

    int dimensions();

    List<float[]> embed(List<String> texts);
}
