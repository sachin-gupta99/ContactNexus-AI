-- Tombstones for deleted sources. Events can arrive late or out of order (a
-- retry, a dead-letter replay, a backfill), so a stale upsert must not bring a
-- deleted contact, interaction or owner back. An upsert whose occurredAt is not
-- after deleted_at is dropped.
CREATE TABLE deleted_source (
    -- contact, interaction, or owner (then source_id = owner_id).
    source_type VARCHAR(32)                 NOT NULL,
    source_id   BIGINT                      NOT NULL,
    owner_id    BIGINT                      NOT NULL,
    -- occurredAt of the delete event. Upserts keep the later one.
    deleted_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    -- Set only for a contact merged into another one: its interactions moved to
    -- this contact, so a late interaction event is stored under it.
    merged_into BIGINT                      NULL,
    PRIMARY KEY (source_type, source_id),
    CONSTRAINT chk_deleted_source_type CHECK (source_type IN ('contact', 'interaction', 'owner'))
);

CREATE INDEX idx_deleted_source_owner ON deleted_source (owner_id);

COMMENT ON TABLE deleted_source IS
    'Tombstones: deleted contacts, interactions and owners (source_id = owner_id). Stale upserts older than deleted_at are dropped.';

-- V1's column comment named Amazon Titan; the model is Gemini (V1 can't be edited).
COMMENT ON COLUMN document_chunk.embedding IS
    'Gemini gemini-embedding-001, 1024 dims, RETRIEVAL_DOCUMENT (cosine). Changing the model or size means re-embedding every row.';
