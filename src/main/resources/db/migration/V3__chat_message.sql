-- Chat memory: each user's conversation with the assistant, one ongoing
-- conversation per user. The newest messages go back to the model with every
-- question, and the UI can show the history after a reload. Only successful
-- exchanges are stored (a user message and its reply, together).
CREATE TABLE chat_message (
    -- Insertion order; ordering uses this, not created_at.
    id         BIGSERIAL                   PRIMARY KEY,
    -- ContactNexus user id, from the verified token. Every query filters on it.
    owner_id   BIGINT                      NOT NULL,
    role       VARCHAR(16)                 NOT NULL,
    content    TEXT                        NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_chat_message_role CHECK (role IN ('user', 'assistant'))
);

CREATE INDEX idx_chat_message_owner ON chat_message (owner_id, id);

COMMENT ON TABLE chat_message IS
    'Per-user chat history (user and assistant turns). Trimmed to the newest messages per owner; wiped on account deletion.';
