package com.bidtakeoff.search.answer;

import java.util.List;

/** What the model is asked to return. Code decides whether to trust it. */
public record AnswerResponse(boolean answered, String answer, List<Citation> citations) {

    /**
     * @param passage number of the passage as given in the prompt (1-based)
     * @param quote   text copied from that passage that supports the answer
     */
    public record Citation(int passage, String quote) {
    }
}
