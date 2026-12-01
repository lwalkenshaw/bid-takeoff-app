-- The id of the request that caused the event, so its effects can be followed across services.
ALTER TABLE outbox_event ADD COLUMN correlation_id varchar(64);
-- The id of the approval that queued this job: its attempts and its call to accounting carry it.
ALTER TABLE sync_job ADD COLUMN correlation_id varchar(64);
