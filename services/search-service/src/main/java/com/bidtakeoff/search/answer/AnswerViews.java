package com.bidtakeoff.search.answer;

import java.util.List;

import com.bidtakeoff.search.query.SearchViews;

public final class AnswerViews {

    private AnswerViews() {
    }

    /**
     * ANSWERED: every quote was found in a retrieved passage and every number is in a quote.
     * UNVERIFIED: the model answered, but code could not confirm it; the problems say why.
     * NOT_IN_DOCUMENTS: nothing relevant was retrieved, or the model said the passages do not answer it.
     */
    public enum Status { ANSWERED, UNVERIFIED, NOT_IN_DOCUMENTS }

    /** @param verified true when code found the quote in a retrieved passage */
    public record VerifiedCitation(String passageId, String documentId, String filename, int page, String section,
            String heading, String quote, boolean verified) {
    }

    public record Answer(String question, Status status, String answer, List<VerifiedCitation> citations,
            List<String> problems, List<SearchViews.Hit> hits, SearchViews.Mode searchMode, String provider, String model,
            String promptVersion) {
    }
}
