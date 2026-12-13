package com.sachingupta.contactnexus.ai.vector;

import com.sachingupta.contactnexus.ai.config.GeminiProperties;
import com.sachingupta.contactnexus.ai.events.ContactEvent;
import com.sachingupta.contactnexus.ai.events.ContactEventHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import static com.sachingupta.contactnexus.ai.vector.ChunkText.CONTACT;
import static com.sachingupta.contactnexus.ai.vector.ChunkText.INTERACTION;

/**
 * Keeps document_chunk in step with the Service's contact events: one embedded
 * row per contact and per interaction.
 *
 * <p>Delivery is at-least-once and can be out of order, so every upsert is checked
 * before Gemini is called: it is dropped when the owner or the source has a
 * tombstone at or after the event's time, or when the stored row is as new or
 * newer. When the text is unchanged (same content hash) only the version and the
 * metadata move forward. A Gemini error propagates, so the listener retries and
 * then dead-letters the message. Each event is one database transaction.
 */
@Slf4j
@Component
@Transactional
public class EmbeddingContactEventHandler implements ContactEventHandler {

    static final String OWNER = "owner";
    /** Merges can chain (1 into 2, 2 into 3); more than this many hops is treated as the end. */
    private static final int MAX_MERGE_HOPS = 5;
    private static final int LONG_TEXT_CHARS = 8_000;

    private final DocumentChunkRepository repo;
    private final EmbeddingModel embeddingModel;
    private final ChunkText chunks;
    private final int dimensions;

    public EmbeddingContactEventHandler(DocumentChunkRepository repo, EmbeddingModel embeddingModel,
                                        GeminiProperties gemini) {
        this.repo = repo;
        this.embeddingModel = embeddingModel;
        this.chunks = new ChunkText(gemini.embeddingModel(), gemini.dimensions());
        this.dimensions = gemini.dimensions();
    }

    @Override
    public void handle(ContactEvent event) {
        Instant at = event.occurredAt();
        if (at == null) {
            log.warn("Dropping {} {} (event {}): no occurredAt", event.eventType(), event.aggregateId(), event.eventId());
            return;
        }
        JsonNode p = event.payload();
        String outcome = switch (event.eventType()) {
            case "contact.created", "contact.updated" -> upsertContact(p, at);
            case "interaction.logged" -> upsertInteraction(p, at);
            case "contact.deleted" -> deleteContact(p, at);
            case "interaction.deleted" -> deleteInteraction(p, at);
            case "contact.owner_deleted" -> deleteOwner(p, at);
            default -> null;
        };
        if (outcome == null) {
            log.debug("Ignoring {} (event {})", event.eventType(), event.eventId());
        } else {
            log.info("{} {} {}: {}", event.eventType(), event.aggregateType(), event.aggregateId(), outcome);
        }
    }

    // ------------------------------------------------------------------ upserts

    private String upsertContact(JsonNode p, Instant at) {
        long owner = p.path("ownerId").asLong();
        long contactId = p.path("contactId").asLong();
        if (blocked(repo.tombstone(OWNER, owner), at) || blocked(repo.tombstone(CONTACT, contactId), at)) {
            return "tombstoned";
        }
        return store(chunks.contact(p), at);
    }

    private String upsertInteraction(JsonNode p, Instant at) {
        long owner = p.path("ownerId").asLong();
        long interactionId = p.path("interactionId").asLong();
        if (blocked(repo.tombstone(OWNER, owner), at) || blocked(repo.tombstone(INTERACTION, interactionId), at)) {
            return "tombstoned";
        }
        // Follow merges to the surviving contact. A plain delete of the contact at
        // or after this event means the interaction is gone too, even if it had no
        // row yet when the delete arrived (for example, it was dead-lettered).
        long contactId = p.path("contactId").asLong();
        for (int hop = 0; hop < MAX_MERGE_HOPS; hop++) {
            Optional<DocumentChunkRepository.Tombstone> t = repo.tombstone(CONTACT, contactId);
            if (t.isEmpty()) break;
            if (t.get().mergedInto() == null) {
                if (blocked(t, at)) return "tombstoned (contact deleted)";
                break;
            }
            contactId = t.get().mergedInto();
        }
        Optional<Chunk> chunk = chunks.interaction(p, contactId);
        return chunk.isEmpty() ? "skipped (blank note)" : store(chunk.get(), at);
    }

    private String store(Chunk chunk, Instant at) {
        Optional<DocumentChunkRepository.ChunkState> existing = repo.find(chunk.sourceType(), chunk.sourceId());
        if (existing.isPresent() && !existing.get().sourceVersionAt().isBefore(at)) {
            return "stale";
        }
        if (existing.isPresent() && Objects.equals(existing.get().contentHash(), chunk.contentHash())) {
            repo.touch(chunk.sourceType(), chunk.sourceId(), chunk.metadata(), at);
            return "unchanged";
        }
        if (chunk.text().length() > LONG_TEXT_CHARS) {
            log.warn("{} {} has {} characters; Gemini may truncate it",
                    chunk.sourceType(), chunk.sourceId(), chunk.text().length());
        }
        float[] embedding = embeddingModel.embed(chunk.text());
        if (embedding.length != dimensions) {
            throw new IllegalStateException("Expected a %d-dimension embedding, got %d"
                    .formatted(dimensions, embedding.length));
        }
        repo.upsert(chunk, embedding, at);
        return "embedded";
    }

    // ------------------------------------------------------------------ deletes

    private String deleteContact(JsonNode p, Instant at) {
        long owner = p.path("ownerId").asLong();
        long contactId = p.path("contactId").asLong();
        JsonNode merged = p.path("mergedInto");
        Long mergedInto = merged.isNumber() ? merged.asLong() : null;

        repo.delete(CONTACT, contactId);
        if (mergedInto != null) {
            repo.moveInteractions(owner, contactId, mergedInto);
        } else {
            for (Long interactionId : repo.interactionIdsOfContact(owner, contactId)) {
                repo.delete(INTERACTION, interactionId);
                repo.addTombstone(INTERACTION, interactionId, owner, at, null);
            }
        }
        repo.addTombstone(CONTACT, contactId, owner, at, mergedInto);
        return mergedInto == null ? "deleted" : "deleted (merged into " + mergedInto + ")";
    }

    private String deleteInteraction(JsonNode p, Instant at) {
        long owner = p.path("ownerId").asLong();
        long interactionId = p.path("interactionId").asLong();
        repo.delete(INTERACTION, interactionId);
        repo.addTombstone(INTERACTION, interactionId, owner, at, null);
        return "deleted";
    }

    private String deleteOwner(JsonNode p, Instant at) {
        long owner = p.path("ownerId").asLong();
        repo.deleteOwner(owner);
        repo.addTombstone(OWNER, owner, owner, at, null);
        return "deleted owner";
    }

    /** A tombstone at or after the event's time wins. */
    private static boolean blocked(Optional<DocumentChunkRepository.Tombstone> tombstone, Instant at) {
        return tombstone.isPresent() && !tombstone.get().deletedAt().isBefore(at);
    }
}
