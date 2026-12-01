package com.bidtakeoff.extraction.takeoff;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.bidtakeoff.extraction.Json;
import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.Events;

/** Starts an extraction for every newly ingested document. */
@Component
public class DocumentIngestedListener {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestedListener.class);

    private final TakeoffService takeoffs;
    private final ExtractionRunner runner;
    private final Json json;

    public DocumentIngestedListener(TakeoffService takeoffs, ExtractionRunner runner, Json json) {
        this.takeoffs = takeoffs;
        this.runner = runner;
        this.json = json;
    }

    @RabbitListener(queues = Events.EXTRACTION_DOCUMENT_INGESTED_QUEUE)
    public void onDocumentIngested(Message message) {
        UUID eventId = UUID.fromString(message.getMessageProperties().getMessageId());
        DocumentIngestedPayload document = json.read(message.getBody(), DocumentIngestedPayload.class);
        if (!takeoffs.accept(eventId, document)) {
            log.info("Event {} for {} was already handled; ignoring the repeat", eventId, document.documentId());
            return;
        }
        // A failed extraction is recorded on the takeoff and can be re-run, so nothing is thrown
        // back at the broker for redelivery.
        runner.run(document.documentId());
    }
}
