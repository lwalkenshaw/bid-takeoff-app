package com.bidtakeoff.search;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.bidtakeoff.search.answer.AnswerService;
import com.bidtakeoff.search.answer.AnswerViews;
import com.bidtakeoff.search.answer.FixtureMissingException;
import com.bidtakeoff.search.query.SearchService;
import com.bidtakeoff.search.query.SearchViews;
import com.bidtakeoff.search.store.PassageStore;

@RestController
@RequestMapping("/api/search")
class SearchController {

    private final SearchService search;
    private final AnswerService answers;
    private final PassageStore store;

    SearchController(SearchService search, AnswerService answers, PassageStore store) {
        this.search = search;
        this.answers = answers;
        this.store = store;
    }

    /** Which documents are searchable, and whether each has vectors or keyword search only. */
    @GetMapping("/documents")
    List<PassageStore.IndexedDocument> documents() {
        return store.documents();
    }

    @GetMapping("/passages")
    SearchViews.Result passages(@RequestParam("q") String query, @RequestParam(required = false) String documentId,
            @RequestParam(defaultValue = "5") int limit) {
        return search.search(required(query, "q"), known(documentId), Math.max(1, Math.min(limit, 20)));
    }

    @PostMapping("/ask")
    AnswerViews.Answer ask(@RequestBody Map<String, Object> body) {
        String question = body.get("question") instanceof String s ? s : null;
        String documentId = body.get("documentId") instanceof String s && !s.isBlank() ? s : null;
        return answers.ask(required(question, "question"), known(documentId));
    }

    /** Replay mode has no recording for this question: say how to ask it for real. */
    @ExceptionHandler(FixtureMissingException.class)
    ProblemDetail noRecording(FixtureMissingException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + ": must not be empty");
        }
        if (value.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + ": expected at most 500 characters");
        }
        return value.strip();
    }

    private String known(String documentId) {
        if (documentId != null && !store.exists(documentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document " + documentId + " has not been indexed");
        }
        return documentId;
    }
}
