package com.bidtakeoff.messaging;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The id of an event this service has already handled. Delivery is at-least-once, so repeats happen. */
@Entity
@Table(name = "processed_event")
public class ProcessedEvent {

    @Id
    private UUID id;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedEvent() {
        // for JPA
    }

    public ProcessedEvent(UUID id, Instant processedAt) {
        this.id = id;
        this.processedAt = processedAt;
    }

    public UUID getId() {
        return id;
    }
}
