package com.bidtakeoff.search.support;

import java.util.List;
import java.util.Map;

import com.bidtakeoff.search.embed.Embedder;
import com.bidtakeoff.search.keyword.KeywordSearch;

/**
 * A stand-in for the embedding model: deterministic, instant, and the right size for the vector
 * column. Each word lights up one dimension, and a few synonyms share a dimension, which is the
 * one property of real embeddings the tests need: a paraphrase lands near the original.
 */
public class FakeEmbedder implements Embedder {

    private static final Map<String, String> SYNONYMS = Map.of("guarantee", "warranty", "thickness", "thick");

    private boolean failing;

    public void failWith(boolean failing) {
        this.failing = failing;
    }

    @Override
    public String model() {
        return "fake-words";
    }

    @Override
    public int dimensions() {
        return 384;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (failing) {
            throw new IllegalStateException("the embedding model is not reachable");
        }
        return texts.stream().map(FakeEmbedder::vector).toList();
    }

    private static float[] vector(String text) {
        float[] vector = new float[384];
        for (String word : KeywordSearch.queryTerms(text)) {
            vector[Math.floorMod(SYNONYMS.getOrDefault(word, word).hashCode(), 384)] += 1;
        }
        vector[0] += 0.01f; // never all zeros: cosine distance is undefined for a zero vector
        return vector;
    }
}
