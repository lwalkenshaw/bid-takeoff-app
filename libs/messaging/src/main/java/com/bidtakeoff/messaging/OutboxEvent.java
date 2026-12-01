package com.bidtakeoff.messaging;

import java.time.Instant;
import java.util.UUID;

import org.slf4j.MDC;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** An event waiting to be relayed to the broker. Its id travels with the message for de-duplication. */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

    /** The logging key and the message header; the same names the HTTP side uses. */
    public static final String CORRELATION_KEY = "requestId";
    public static final String CORRELATION_HEADER = "X-Request-Id";


    @Id
    private UUID id;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** The request this event came from; sent with the message so consumers log under the same id. */
    @Column(name = "correlation_id")
    private String correlationId;

    protected OutboxEvent() {
        // for JPA
    }

    public OutboxEvent(String type, String payload, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.type = type;
        this.payload = payload;
        this.createdAt = createdAt;
        this.correlationId = MDC.get(CORRELATION_KEY);
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void markPublished(Instant when) {
        this.publishedAt = when;
    }

    public UUID getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
