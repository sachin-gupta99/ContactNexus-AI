package com.sachingupta.contactnexus.ai.vector;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory DocumentChunkRepository with the same version guards as the SQL. */
class InMemoryDocumentChunkRepository implements DocumentChunkRepository {

    record Row(long ownerId, String sourceType, long sourceId, String text,
               Map<String, Object> metadata, float[] embedding, Instant versionAt) {
    }

    final Map<String, Row> rows = new HashMap<>();
    final Map<String, Tombstone> tombstones = new HashMap<>();
    final Map<String, Long> tombstoneOwners = new HashMap<>();
    int calls;

    private static String key(String type, long id) {
        return type + ":" + id;
    }

    Row row(String type, long id) {
        return rows.get(key(type, id));
    }

    @Override
    public Optional<ChunkState> find(String sourceType, long sourceId) {
        calls++;
        Row r = rows.get(key(sourceType, sourceId));
        return r == null ? Optional.empty()
                : Optional.of(new ChunkState(r.versionAt(), (String) r.metadata().get("contentHash")));
    }

    @Override
    public void upsert(Chunk chunk, float[] embedding, Instant versionAt) {
        calls++;
        String k = key(chunk.sourceType(), chunk.sourceId());
        Row existing = rows.get(k);
        if (existing != null && !existing.versionAt().isBefore(versionAt)) return;
        rows.put(k, new Row(chunk.ownerId(), chunk.sourceType(), chunk.sourceId(), chunk.text(),
                new LinkedHashMap<>(chunk.metadata()), embedding, versionAt));
    }

    @Override
    public void touch(String sourceType, long sourceId, Map<String, Object> metadata, Instant versionAt) {
        calls++;
        String k = key(sourceType, sourceId);
        Row r = rows.get(k);
        if (r == null || !r.versionAt().isBefore(versionAt)) return;
        rows.put(k, new Row(r.ownerId(), r.sourceType(), r.sourceId(), r.text(),
                new LinkedHashMap<>(metadata), r.embedding(), versionAt));
    }

    @Override
    public void delete(String sourceType, long sourceId) {
        calls++;
        rows.remove(key(sourceType, sourceId));
    }

    @Override
    public List<Long> interactionIdsOfContact(long ownerId, long contactId) {
        calls++;
        return rows.values().stream()
                .filter(r -> r.ownerId() == ownerId && r.sourceType().equals("interaction"))
                .filter(r -> String.valueOf(contactId).equals(String.valueOf(r.metadata().get("contactId"))))
                .map(Row::sourceId).sorted().toList();
    }

    @Override
    public void moveInteractions(long ownerId, long fromContactId, long toContactId) {
        calls++;
        for (Long id : interactionIdsOfContact(ownerId, fromContactId)) {
            rows.get(key("interaction", id)).metadata().put("contactId", toContactId);
        }
    }

    @Override
    public void deleteOwner(long ownerId) {
        calls++;
        rows.values().removeIf(r -> r.ownerId() == ownerId);
    }

    @Override
    public Optional<Tombstone> tombstone(String sourceType, long sourceId) {
        calls++;
        return Optional.ofNullable(tombstones.get(key(sourceType, sourceId)));
    }

    @Override
    public void addTombstone(String sourceType, long sourceId, long ownerId, Instant deletedAt, Long mergedInto) {
        calls++;
        String k = key(sourceType, sourceId);
        Tombstone existing = tombstones.get(k);
        if (existing != null && !existing.deletedAt().isBefore(deletedAt)) return;
        tombstones.put(k, new Tombstone(deletedAt, mergedInto));
        tombstoneOwners.put(k, ownerId);
    }
}
