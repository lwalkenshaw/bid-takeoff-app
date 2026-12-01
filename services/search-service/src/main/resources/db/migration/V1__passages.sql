-- The vector type and its operators live in the public schema, shared by the whole database.
CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;

CREATE TABLE document (
    id              varchar(32)  PRIMARY KEY,
    filename        varchar(255) NOT NULL,
    sha256          char(64)     NOT NULL,
    passage_count   integer      NOT NULL,
    indexed_at      timestamptz  NOT NULL,
    -- Why this document has no vectors, when embedding failed. Keyword search still covers it.
    embedding_error text
);

CREATE TABLE passage (
    id              varchar(64)  PRIMARY KEY,
    document_id     varchar(32)  NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    position        integer      NOT NULL,
    page            integer      NOT NULL,
    section         varchar(16),
    heading         varchar(80)  NOT NULL,
    content         text         NOT NULL,
    start_offset    integer      NOT NULL,
    end_offset      integer      NOT NULL,
    -- Kept per row, so vectors from different models are never compared with each other.
    embedding_model varchar(64),
    -- 384 dimensions: all-MiniLM-L6-v2. A model with another size needs a new column and index.
    embedding       public.vector(384)
);

CREATE INDEX passage_document_idx ON passage (document_id, position);

-- Approximate nearest neighbour search by cosine distance.
CREATE INDEX passage_embedding_idx ON passage USING hnsw (embedding public.vector_cosine_ops);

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
