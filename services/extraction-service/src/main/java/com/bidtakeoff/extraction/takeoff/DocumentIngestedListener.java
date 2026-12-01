package com.bidtakeoff.extraction.takeoff;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.EventConsumer;
import com.bidtakeoff.messaging.Events;

/** Starts an extraction for every newly ingested document. */
@Component
public class DocumentIngestedListener {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestedListener.class);

    private final TakeoffService takeoffs;
    private final ExtractionRunner runner;
    private final EventConsumer consumer;

    public DocumentIngestedListener(TakeoffService takeoffs, ExtractionRunner runner, EventConsumer consumer) {
        this.takeoffs = takeoffs;
        this.runner = runner;
        this.consumer = consumer;
    }

    @RabbitListener(queues = Events.EXTRACTION_DOCUMENT_INGESTED_QUEUE)
    public void onDocumentIngested(Message message) {
        consumer.handle(message, DocumentIngestedPayload.class, (eventId, document) -> {
            TakeoffService.Accepted accepted = takeoffs.accept(eventId, document);
            if (accepted != TakeoffService.Accepted.NEW) {
                log.info("Event {} for {}: {}; not extracting again", eventId, document.documentId(), accepted);
                return;
            }
            // A failed extraction is recorded on the takeoff and can be re-run, so only a failure
            // to record the document at all is retried and, in the end, parked.
            runner.run(document.documentId());
        });
    }
}
