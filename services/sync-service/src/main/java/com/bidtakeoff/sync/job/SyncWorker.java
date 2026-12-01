package com.bidtakeoff.sync.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Wakes up on a timer and makes the attempts that are due. */
@Component
class SyncWorker {

    private final SyncService sync;

    SyncWorker(SyncService sync) {
        this.sync = sync;
    }

    @Scheduled(fixedDelayString = "${app.sync.poll-ms:1000}")
    void tick() {
        sync.runDue();
    }
}
