package com.bidtakeoff.sync.job;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sync/jobs")
class SyncController {

    private final SyncService sync;

    SyncController(SyncService sync) {
        this.sync = sync;
    }

    @GetMapping
    List<SyncViews.Job> list() {
        return sync.list();
    }

    @GetMapping("/{documentId}")
    SyncViews.Job get(@PathVariable String documentId) {
        return sync.get(documentId);
    }

    /** 202: the next attempt is made in the background; poll the job for progress. */
    @PostMapping("/{documentId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    SyncViews.Job retry(@PathVariable String documentId, Authentication authentication) {
        sync.retry(documentId, authentication.getName());
        return sync.get(documentId);
    }
}
