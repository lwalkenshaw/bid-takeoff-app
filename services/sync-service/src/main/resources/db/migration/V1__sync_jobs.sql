CREATE TABLE sync_job (
    document_id      varchar(32)  PRIMARY KEY,
    project_name     varchar(255) NOT NULL,
    approved_by      varchar(255),
    status           varchar(16)  NOT NULL,
    -- Sent on every attempt, so accounting can tell a retry from a new estimate.
    idempotency_key  varchar(64)  NOT NULL,
    -- The exact bytes sent. A retry must send the same payload under the same key.
    payload_json     text         NOT NULL,
    line_count       integer      NOT NULL,
    attempts         integer      NOT NULL,
    -- When the next attempt is due. While an attempt runs, this is its lease expiry.
    next_attempt_at  timestamptz,
    estimate_id      varchar(64),
    last_error       text,
    history_json     text         NOT NULL,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL
);

CREATE INDEX sync_job_due_idx ON sync_job (next_attempt_at) WHERE status = 'PENDING';

-- Webhook events already applied. Accounting may deliver the same event more than once.
CREATE TABLE webhook_event (
    id          varchar(64) PRIMARY KEY,
    received_at timestamptz NOT NULL
);

CREATE TABLE outbox_event (
    id           uuid        PRIMARY KEY,
    type         varchar(64) NOT NULL,
    payload      text        NOT NULL,
    created_at   timestamptz NOT NULL,
    published_at timestamptz
);

CREATE INDEX outbox_event_unpublished_idx ON outbox_event (created_at) WHERE published_at IS NULL;

CREATE TABLE processed_event (
    id           uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL
);
