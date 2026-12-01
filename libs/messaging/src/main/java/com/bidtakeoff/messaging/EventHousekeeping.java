package com.bidtakeoff.messaging;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the two bookkeeping tables from growing forever. Published outbox rows are only a record
 * after the fact. Processed-event ids must outlive any redelivery, so they are kept much longer
 * than a message can sit in a queue or a dead-letter queue before someone replays it.
 */
@Component
public class EventHousekeeping {

    static final Duration KEEP_PUBLISHED = Duration.ofDays(7);
    static final Duration KEEP_PROCESSED = Duration.ofDays(30);

    private static final Logger log = LoggerFactory.getLogger(EventHousekeeping.class);

    private final OutboxRepository outbox;
    private final ProcessedEventRepository processed;
    private final Clock clock;

    public EventHousekeeping(OutboxRepository outbox, ProcessedEventRepository processed, Clock clock) {
        this.outbox = outbox;
        this.processed = processed;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${app.messaging.prune-every-ms:3600000}", fixedDelayString = "${app.messaging.prune-every-ms:3600000}")
    @Transactional
    public int prune() {
        Instant now = clock.instant();
        // Unpublished rows are never removed, however old: they are still owed to the broker.
        int removed = outbox.deletePublishedBefore(now.minus(KEEP_PUBLISHED)) + processed.deleteProcessedBefore(now.minus(KEEP_PROCESSED));
        if (removed > 0) {
            log.info("Pruned {} old outbox and processed-event row(s)", removed);
        }
        return removed;
    }
}
