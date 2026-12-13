package com.sachingupta.contactnexus.ai.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * JdbcTemplate implementation. Embeddings are sent as pgvector's text form
 * ({@code '[0.1,0.2,...]'::vector}), so no pgvector JDBC type is needed.
 */
@Repository
public class JdbcDocumentChunkRepository implements DocumentChunkRepository {

    private static final String UPSERT = """
            INSERT INTO document_chunk
                (id, owner_id, source_type, source_id, chunk_index, content, metadata, embedding, source_version_at)
            VALUES (?, ?, ?, ?, 0, ?, ?::jsonb, ?::vector, ?)
            ON CONFLICT (source_type, source_id, chunk_index) DO UPDATE SET
                owner_id = EXCLUDED.owner_id,
                content = EXCLUDED.content,
                metadata = EXCLUDED.metadata,
                embedding = EXCLUDED.embedding,
                source_version_at = EXCLUDED.source_version_at,
                updated_at = now()
            WHERE document_chunk.source_version_at < EXCLUDED.source_version_at""";

    private static final String ADD_TOMBSTONE = """
            INSERT INTO deleted_source (source_type, source_id, owner_id, deleted_at, merged_into)
            VALUES (?, ?, ?, ?, ?::bigint)
            ON CONFLICT (source_type, source_id) DO UPDATE SET
                owner_id = EXCLUDED.owner_id,
                deleted_at = EXCLUDED.deleted_at,
                merged_into = EXCLUDED.merged_into
            WHERE deleted_source.deleted_at < EXCLUDED.deleted_at""";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcDocumentChunkRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<ChunkState> find(String sourceType, long sourceId) {
        return jdbc.query("""
                        SELECT source_version_at, metadata->>'contentHash' FROM document_chunk
                        WHERE source_type = ? AND source_id = ? AND chunk_index = 0""",
                (rs, n) -> new ChunkState(instant(rs, 1), rs.getString(2)), sourceType, sourceId)
                .stream().findFirst();
    }

    @Override
    public void upsert(Chunk chunk, float[] embedding, Instant versionAt) {
        jdbc.update(UPSERT, UUID.randomUUID(), chunk.ownerId(), chunk.sourceType(), chunk.sourceId(),
                chunk.text(), json.writeValueAsString(chunk.metadata()), vector(embedding), timestamp(versionAt));
    }

    @Override
    public void touch(String sourceType, long sourceId, Map<String, Object> metadata, Instant versionAt) {
        jdbc.update("""
                        UPDATE document_chunk SET metadata = ?::jsonb, source_version_at = ?, updated_at = now()
                        WHERE source_type = ? AND source_id = ? AND chunk_index = 0 AND source_version_at < ?""",
                json.writeValueAsString(metadata), timestamp(versionAt), sourceType, sourceId, timestamp(versionAt));
    }

    @Override
    public void delete(String sourceType, long sourceId) {
        jdbc.update("DELETE FROM document_chunk WHERE source_type = ? AND source_id = ?", sourceType, sourceId);
    }

    @Override
    public List<Long> interactionIdsOfContact(long ownerId, long contactId) {
        return jdbc.queryForList("""
                        SELECT source_id FROM document_chunk
                        WHERE owner_id = ? AND source_type = 'interaction' AND metadata->>'contactId' = ?
                        ORDER BY source_id""",
                Long.class, ownerId, String.valueOf(contactId));
    }

    @Override
    public void moveInteractions(long ownerId, long fromContactId, long toContactId) {
        jdbc.update("""
                        UPDATE document_chunk
                        SET metadata = jsonb_set(metadata, '{contactId}', to_jsonb(?::bigint)), updated_at = now()
                        WHERE owner_id = ? AND source_type = 'interaction' AND metadata->>'contactId' = ?""",
                toContactId, ownerId, String.valueOf(fromContactId));
    }

    @Override
    public void deleteOwner(long ownerId) {
        jdbc.update("DELETE FROM document_chunk WHERE owner_id = ?", ownerId);
    }

    @Override
    public Optional<Tombstone> tombstone(String sourceType, long sourceId) {
        return jdbc.query("SELECT deleted_at, merged_into FROM deleted_source WHERE source_type = ? AND source_id = ?",
                (rs, n) -> new Tombstone(instant(rs, 1), rs.getObject(2, Long.class)), sourceType, sourceId)
                .stream().findFirst();
    }

    @Override
    public void addTombstone(String sourceType, long sourceId, long ownerId, Instant deletedAt, Long mergedInto) {
        jdbc.update(ADD_TOMBSTONE, sourceType, sourceId, ownerId, timestamp(deletedAt), mergedInto);
    }

    // ------------------------------------------------------------------ helpers

    private static OffsetDateTime timestamp(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, int column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    static String vector(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 8).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
