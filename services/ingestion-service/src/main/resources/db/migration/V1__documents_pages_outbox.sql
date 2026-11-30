CREATE TABLE document (
    id          varchar(32)  PRIMARY KEY,
    filename    varchar(255) NOT NULL,
    sha256      varchar(64)  NOT NULL UNIQUE,
    uploaded_at timestamptz  NOT NULL,
    uploaded_by varchar(100) NOT NULL,
    status      varchar(16)  NOT NULL,
    error       text,
    page_count  integer      NOT NULL DEFAULT 0
);

CREATE TABLE document_page (
    id                 bigserial PRIMARY KEY,
    document_id        varchar(32) NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    page_number        integer     NOT NULL,
    text               text        NOT NULL,
    method             varchar(8)  NOT NULL,
    ocr_confidence     double precision,
    raw_ocr_confidence double precision,
    UNIQUE (document_id, page_number)
);

-- Transactional outbox: an event is written in the same transaction as the change it reports,
-- and a separate publisher relays it to the broker. See OutboxPublisher.
CREATE TABLE outbox_event (
    id           uuid        PRIMARY KEY,
    type         varchar(64) NOT NULL,
    payload      text        NOT NULL,
    created_at   timestamptz NOT NULL,
    published_at timestamptz
);

CREATE INDEX outbox_event_unpublished_idx ON outbox_event (created_at) WHERE published_at IS NULL;
