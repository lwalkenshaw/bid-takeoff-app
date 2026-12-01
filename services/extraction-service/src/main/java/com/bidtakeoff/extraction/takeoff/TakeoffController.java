package com.bidtakeoff.extraction.takeoff;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/extraction/takeoffs/{documentId}")
class TakeoffController {

    private final TakeoffService takeoffs;
    private final ExtractionRunner runner;

    TakeoffController(TakeoffService takeoffs, ExtractionRunner runner) {
        this.takeoffs = takeoffs;
        this.runner = runner;
    }

    @GetMapping
    TakeoffViews.Detail get(@PathVariable String documentId) {
        return takeoffs.get(documentId);
    }

    /** 202: the model is asked again in the background; poll the takeoff for the result. */
    @PostMapping("/extract")
    @ResponseStatus(HttpStatus.ACCEPTED)
    TakeoffViews.Detail reextract(@PathVariable String documentId) {
        takeoffs.prepareReextract(documentId);
        runner.runInBackground(documentId);
        return takeoffs.get(documentId);
    }

    @PatchMapping("/items/{itemId}")
    TakeoffViews.Detail updateItem(@PathVariable String documentId, @PathVariable String itemId,
            @RequestBody Map<String, Object> body, Authentication authentication) {
        takeoffs.updateItem(documentId, itemId, body, authentication.getName());
        return takeoffs.get(documentId);
    }

    @PostMapping("/items/{itemId}/approve")
    TakeoffViews.Detail approveItem(@PathVariable String documentId, @PathVariable String itemId,
            @RequestBody(required = false) Map<String, Object> body, Authentication authentication) {
        takeoffs.approveItem(documentId, itemId, note(body), authentication.getName());
        return takeoffs.get(documentId);
    }

    @PostMapping("/items/{itemId}/reject")
    TakeoffViews.Detail rejectItem(@PathVariable String documentId, @PathVariable String itemId,
            @RequestBody(required = false) Map<String, Object> body, Authentication authentication) {
        takeoffs.rejectItem(documentId, itemId, note(body), authentication.getName());
        return takeoffs.get(documentId);
    }

    @PostMapping("/approve")
    TakeoffViews.Detail approve(@PathVariable String documentId, Authentication authentication) {
        takeoffs.approveTakeoff(documentId, authentication.getName());
        return takeoffs.get(documentId);
    }

    private static String note(Map<String, Object> body) {
        return body != null && body.get("note") instanceof String note ? note : null;
    }
}
