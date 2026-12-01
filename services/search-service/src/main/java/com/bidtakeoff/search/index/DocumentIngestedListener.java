package com.bidtakeoff.search.index;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.EventConsumer;
import com.bidtakeoff.messaging.Events;

/** Indexes every newly ingested document. Search has its own queue, so it never competes with extraction. */
@Component
public class DocumentIngestedListener {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestedListener.class);

    private final DocumentIndexer indexer;
    private final EventConsumer consumer;

    public DocumentIngestedListener(DocumentIndexer indexer, EventConsumer consumer) {
        this.indexer = indexer;
        this.consumer = consumer;
    }

    @RabbitListener(queues = Events.SEARCH_DOCUMENT_INGESTED_QUEUE)
    public void onDocumentIngested(Message message) {
        consumer.handle(message, DocumentIngestedPayload.class, (eventId, document) -> {
            if (!indexer.index(eventId, document)) {
                log.info("Event {} for {} was already handled; ignoring the repeat", eventId, document.documentId());
            }
        });
    }
}
