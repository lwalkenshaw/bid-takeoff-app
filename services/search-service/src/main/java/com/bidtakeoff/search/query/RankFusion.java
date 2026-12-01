package com.bidtakeoff.search.query;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal rank fusion. A BM25 score and a cosine similarity are not on the same scale, so the
 * keyword and vector lists are merged by position, not by score: each list gives a passage
 * 1 / (k + rank), and the sums are sorted.
 */
public final class RankFusion {

    /** The usual constant: damps the gap between rank 1 and rank 2 so one list cannot dominate. */
    public static final int K = 60;

    private RankFusion() {
    }

    public record Fused(String id, double score) {
    }

    public static List<Fused> fuse(List<List<String>> rankedIdLists) {
        Map<String, Double> scores = new LinkedHashMap<>();
        for (List<String> ids : rankedIdLists) {
            for (int rank = 0; rank < ids.size(); rank++) {
                scores.merge(ids.get(rank), 1.0 / (K + rank + 1), Double::sum);
            }
        }
        return scores.entrySet().stream().map(entry -> new Fused(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingDouble(Fused::score).reversed()).toList();
    }
}
