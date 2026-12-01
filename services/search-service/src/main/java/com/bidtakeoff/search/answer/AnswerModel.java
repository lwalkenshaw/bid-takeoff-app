package com.bidtakeoff.search.answer;

import java.util.List;

import com.bidtakeoff.search.query.SearchViews.Hit;

/** Asks a model to answer a question from retrieved passages. Live, recorded and replayed versions exist. */
public interface AnswerModel {

    /** For example "anthropic", "replay:fixtures" or "record:anthropic". */
    String name();

    String model();

    /** @param scope identifies the documents searched, so the same question about another bid is a different recording */
    AnswerResponse answer(String question, List<String> scope, List<Hit> hits);
}
