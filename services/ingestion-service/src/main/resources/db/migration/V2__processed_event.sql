-- Ids of events this service has handled. Unused by ingestion today (it only publishes), but the
-- shared messaging library maps the table, and Hibernate checks that every mapped table exists.
CREATE TABLE processed_event (
    id           uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL
);
