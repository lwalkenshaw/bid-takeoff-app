package com.bidtakeoff.search.answer;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.bidtakeoff.search.answer.AnswerViews.Answer;
import com.bidtakeoff.search.answer.AnswerViews.Status;
import com.bidtakeoff.search.query.SearchService;
import com.bidtakeoff.search.query.SearchViews;
import com.bidtakeoff.search.store.PassageStore;

/** Retrieval-augmented answering: search, ask the model, then verify in code. */
@Service
public class AnswerService {

    private final SearchService search;
    private final PassageStore store;
    private final AnswerModel model;
    private final int passages;

    public AnswerService(SearchService search, PassageStore store, AnswerModel model,
            @Value("${app.answers.passages}") int passages) {
        this.search = search;
        this.store = store;
        this.model = model;
        this.passages = passages;
    }

    /** @param documentId ask about one document, or every document when null */
    public Answer ask(String question, String documentId) {
        SearchViews.Result result = search.search(question, documentId, passages);
        // Nothing retrieved: "not in the documents", without spending a model call.
        if (result.hits().isEmpty()) {
            return answer(question, result, Status.NOT_IN_DOCUMENTS, null, List.of(), List.of());
        }
        List<String> scope = store.documents().stream()
                .filter(document -> documentId == null || document.id().equals(documentId))
                .map(document -> document.sha256().substring(0, 16)).toList();
        AnswerResponse response = model.answer(question, scope, result.hits());
        if (!response.answered() || response.answer().isBlank()) {
            return answer(question, result, Status.NOT_IN_DOCUMENTS, null, List.of(), List.of());
        }
        AnswerVerifier.Verification verification = AnswerVerifier.verify(response, result.hits());
        return answer(question, result, verification.problems().isEmpty() ? Status.ANSWERED : Status.UNVERIFIED,
                response.answer().strip(), verification.citations(), verification.problems());
    }

    private Answer answer(String question, SearchViews.Result result, Status status, String text,
            List<AnswerViews.VerifiedCitation> citations, List<String> problems) {
        return new Answer(question, status, text, citations, problems, result.hits(), result.mode(), model.name(),
                model.model(), AnswerPrompt.VERSION);
    }
}
