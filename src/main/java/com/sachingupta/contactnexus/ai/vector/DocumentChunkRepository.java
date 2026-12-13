package com.sachingupta.contactnexus.ai.vector;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * document_chunk and deleted_source. One chunk per source for now, so every
 * method works on {@code chunk_index = 0}. Version guards live in the SQL: a write
 * never replaces a row with a newer {@code source_version_at}.
 */
public interface DocumentChunkRepository {

    record ChunkState(Instant sourceVersionAt, String contentHash) {
    }

    record Tombstone(Instant deletedAt, Long mergedInto) {
    }

    Optional<ChunkState> find(String sourceType, long sourceId);

    /** Inserts, or replaces the row only if it is older than {@code versionAt}. */
    void upsert(Chunk chunk, float[] embedding, Instant versionAt);

    /** The text is unchanged: refresh the metadata and advance the version, keep the embedding. */
    void touch(String sourceType, long sourceId, Map<String, Object> metadata, Instant versionAt);

    void delete(String sourceType, long sourceId);

    List<Long> interactionIdsOfContact(long ownerId, long contactId);

    /** After a merge: the contact's interaction rows now belong to the survivor. */
    void moveInteractions(long ownerId, long fromContactId, long toContactId);

    void deleteOwner(long ownerId);

    Optional<Tombstone> tombstone(String sourceType, long sourceId);

    /** Keeps the later {@code deletedAt} (and its {@code mergedInto}) when one exists. */
    void addTombstone(String sourceType, long sourceId, long ownerId, Instant deletedAt, Long mergedInto);
}
