package com.bidtakeoff.sync.job;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.bidtakeoff.messaging.Events;
import com.bidtakeoff.messaging.TakeoffApprovedPayload;

import tools.jackson.databind.json.JsonMapper;

/** Queues every approved takeoff for posting to accounting. */
@Component
public class TakeoffApprovedListener {

    private static final Logger log = LoggerFactory.getLogger(TakeoffApprovedListener.class);

    private final SyncService sync;
    private final JsonMapper json;

    public TakeoffApprovedListener(SyncService sync, JsonMapper json) {
        this.sync = sync;
        this.json = json;
    }

    @RabbitListener(queues = Events.SYNC_TAKEOFF_APPROVED_QUEUE)
    public void onTakeoffApproved(Message message) {
        UUID eventId = UUID.fromString(message.getMessageProperties().getMessageId());
        TakeoffApprovedPayload takeoff = json.readValue(message.getBody(), TakeoffApprovedPayload.class);
        if (!sync.accept(eventId, takeoff)) {
            log.info("Event {} for {} was already handled; ignoring the repeat", eventId, takeoff.documentId());
        }
    }
}
