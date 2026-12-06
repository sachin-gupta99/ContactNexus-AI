-- V1: vector store for the AI service's RAG (contacts, interactions, profile).
--
-- Lives in the AI service's own database (contact-nexus-ai). It is filled from
-- ContactNexus-Service's events (RabbitMQ), never by reading that service's tables.
--
-- On Neon the extension is created once by the database owner during setup
-- (the app's role can't create extensions); IF NOT EXISTS then skips it here.
-- On a local or test Postgres with pgvector, this creates it.
CREATE EXTENSION IF NOT EXISTS vector;

-- One row per chunk of text that can be retrieved. A contact is usually one
-- chunk; a long note can be several (chunk_index 0..n).
CREATE TABLE document_chunk (
    id                UUID         PRIMARY KEY,
    -- ContactNexus user who owns the data. EVERY query filters on it, with the
    -- value taken from the caller's JWT, never from the model.
    owner_id          BIGINT       NOT NULL,
    -- What the chunk came from: contact, interaction, profile.
    source_type       VARCHAR(32)  NOT NULL,
    source_id         BIGINT       NOT NULL,
    chunk_index       INT          NOT NULL DEFAULT 0,
    -- The text that was embedded and is shown to the model.
    content           TEXT         NOT NULL,
    -- Extra filterable fields (tags, contact name, interaction type, ...).
    metadata          JSONB        NOT NULL DEFAULT '{}'::jsonb,
    -- Amazon Titan Text Embeddings V2, 1024 dimensions. Changing the model or
    -- size means re-embedding every row.
    embedding         vector(1024) NOT NULL,
    -- Keyword side of hybrid search. 'simple' = no stemming, so names and
    -- emails match exactly.
    content_tsv       tsvector     GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED,
    -- occurredAt of the event that produced this version. An event older than
    -- this is stale (redelivered or out of order) and is ignored.
    source_version_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    created_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uq_document_chunk_source UNIQUE (source_type, source_id, chunk_index),
    CONSTRAINT chk_document_chunk_source_type CHECK (source_type IN ('contact', 'interaction', 'profile'))
);

-- Semantic search: approximate nearest neighbours by cosine distance (<=>).
-- With the owner_id filter, set hnsw.iterative_scan (pgvector 0.8+) so a
-- filtered query still returns enough rows.
CREATE INDEX idx_document_chunk_embedding ON document_chunk USING hnsw (embedding vector_cosine_ops);
-- Keyword search.
CREATE INDEX idx_document_chunk_tsv ON document_chunk USING gin (content_tsv);
-- Per-user filtering and "delete everything for this owner / this contact".
CREATE INDEX idx_document_chunk_owner_source ON document_chunk (owner_id, source_type, source_id);
