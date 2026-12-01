package com.bidtakeoff.search.index;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.bidtakeoff.messaging.DocumentIngestedPayload;
import com.bidtakeoff.messaging.Events;

import tools.jackson.databind.json.JsonMapper;

/** Indexes every newly ingested document. Search has its own queue, so it never competes with extraction. */
@Component
public class DocumentIngestedListener {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestedListener.class);

    private final DocumentIndexer indexer;
    private final JsonMapper json;

    public DocumentIngestedListener(DocumentIndexer indexer, JsonMapper json) {
        this.indexer = indexer;
        this.json = json;
    }

    @RabbitListener(queues = Events.SEARCH_DOCUMENT_INGESTED_QUEUE)
    public void onDocumentIngested(Message message) {
        UUID eventId = UUID.fromString(message.getMessageProperties().getMessageId());
        DocumentIngestedPayload document = json.readValue(message.getBody(), DocumentIngestedPayload.class);
        if (!indexer.index(eventId, document)) {
            log.info("Event {} for {} was already handled; ignoring the repeat", eventId, document.documentId());
        }
    }
}
