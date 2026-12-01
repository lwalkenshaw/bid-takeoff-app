-- The id of the request that caused the event, so its effects can be followed across services.
ALTER TABLE outbox_event ADD COLUMN correlation_id varchar(64);
