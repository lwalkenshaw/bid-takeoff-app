package com.bidtakeoff.search.query;

import java.util.List;

public final class SearchViews {

    private SearchViews() {
    }

    public enum Mode { KEYWORD, HYBRID }

    /** Where a hit stood in each ranking before they were merged; null when that ranking did not find it. */
    public record Retrieval(Integer keywordRank, Integer vectorRank, Double similarity) {
    }

    /** @param matched the query words found in the passage */
    public record Hit(String passageId, String documentId, String filename, int page, String section, String heading,
            String text, int start, int end, double score, List<String> matched, Retrieval retrieval) {
    }

    /** @param fallbackReason why a search that should have been hybrid came back keyword only */
    public record Result(Mode mode, String fallbackReason, List<Hit> hits) {
    }
}
