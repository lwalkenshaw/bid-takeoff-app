CREATE TABLE takeoff (
    document_id    varchar(32)  PRIMARY KEY,
    filename       varchar(255) NOT NULL,
    sha256         varchar(64)  NOT NULL,
    status         varchar(16)  NOT NULL,
    error          text,
    provider       varchar(64),
    model          varchar(64),
    prompt_version varchar(64),
    extracted_at   timestamptz,
    duration_ms    bigint,
    notes_json     text NOT NULL,
    rejected_json  text NOT NULL,
    -- The page text as it arrived in the event, kept so extraction can be re-run and every check
    -- repeated without asking the ingestion service for anything.
    pages_json     text NOT NULL
);

CREATE TABLE takeoff_item (
    id               varchar(48) PRIMARY KEY,
    document_id      varchar(32) NOT NULL REFERENCES takeoff (document_id) ON DELETE CASCADE,
    position         integer     NOT NULL,
    item_ref         varchar(60),
    spec_section     varchar(20)  NOT NULL,
    description      varchar(200) NOT NULL,
    material         varchar(32)  NOT NULL,
    gauge            integer,
    finish           varchar(80),
    quantity         double precision NOT NULL,
    unit             varchar(4)   NOT NULL,
    alternate        boolean      NOT NULL,
    source_page      integer      NOT NULL,
    source_quote     text         NOT NULL,
    model_confidence double precision NOT NULL,
    status           varchar(16)  NOT NULL,
    flags_json       text NOT NULL,
    -- Audit trail: every change by a person, with the model's original value.
    edits_json       text NOT NULL
);

CREATE INDEX takeoff_item_document_idx ON takeoff_item (document_id, position);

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
