package com.sachingupta.contactnexus.ai.vector;

import com.sachingupta.contactnexus.ai.config.GeminiProperties;
import com.sachingupta.contactnexus.ai.events.ContactEvent;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingContactEventHandlerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant T1 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-02T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-12-03T10:00:00Z");
    private static final long OWNER = 7;

    /** Counts calls; returns 1024 floats unless told to fail or return the wrong size. */
    static class StubEmbeddingModel implements EmbeddingModel {
        int calls;
        RuntimeException failWith;
        int size = 1024;

        @Override
        public float[] embed(String text) {
            calls++;
            if (failWith != null) throw failWith;
            return new float[size];
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public float[] embed(Document document) {
            throw new UnsupportedOperationException();
        }
    }

    private final InMemoryDocumentChunkRepository repo = new InMemoryDocumentChunkRepository();
    private final StubEmbeddingModel gemini = new StubEmbeddingModel();
    private final EmbeddingContactEventHandler handler = new EmbeddingContactEventHandler(
            repo, gemini, new GeminiProperties("/ssm/key", "gemini-embedding-001", 1024));

    // ------------------------------------------------------------------ events

    private static ContactEvent event(String type, String aggregateType, long id, Instant at, String payload) {
        return new ContactEvent(UUID.randomUUID(), type, aggregateType, String.valueOf(id), at, JSON.readTree(payload));
    }

    private static ContactEvent contact(String type, long id, Instant at, String notes) {
        return event(type, "contact", id, at, """
                {"contactId":%d,"ownerId":%d,"firstName":"Ravi","notes":"%s","tags":[],"favorite":false}"""
                .formatted(id, OWNER, notes));
    }

    private static ContactEvent contactDeleted(long id, Instant at, Long mergedInto) {
        String merged = mergedInto == null ? "" : ",\"mergedInto\":" + mergedInto;
        return event("contact.deleted", "contact", id, at,
                "{\"contactId\":%d,\"ownerId\":%d%s}".formatted(id, OWNER, merged));
    }

    private static ContactEvent interaction(long id, long contactId, Instant at, String note) {
        return event("interaction.logged", "interaction", id, at, """
                {"interactionId":%d,"contactId":%d,"ownerId":%d,"type":"CALL","note":"%s","occurredAt":"2026-11-30T18:45:00Z"}"""
                .formatted(id, contactId, OWNER, note));
    }

    // ------------------------------------------------------------------ upserts

    @Test
    void createdContactIsEmbeddedAndStored() {
        handler.handle(contact("contact.created", 1, T1, "hello"));

        assertThat(gemini.calls).isEqualTo(1);
        assertThat(repo.row("contact", 1).versionAt()).isEqualTo(T1);
        assertThat(repo.row("contact", 1).text()).contains("Contact: Ravi", "Notes: hello");
        assertThat(repo.row("contact", 1).ownerId()).isEqualTo(OWNER);
    }

    @Test
    void duplicateEventIsSkippedWithoutGemini() {
        ContactEvent e = contact("contact.created", 1, T1, "hello");
        handler.handle(e);
        handler.handle(e);

        assertThat(gemini.calls).isEqualTo(1);
    }

    @Test
    void olderEventAfterNewerIsSkipped() {
        handler.handle(contact("contact.updated", 1, T2, "new"));
        handler.handle(contact("contact.updated", 1, T1, "old"));

        assertThat(gemini.calls).isEqualTo(1);
        assertThat(repo.row("contact", 1).versionAt()).isEqualTo(T2);
        assertThat(repo.row("contact", 1).text()).contains("Notes: new");
    }

    @Test
    void unchangedTextOnlyAdvancesVersion() {
        handler.handle(contact("contact.updated", 1, T1, "same"));
        handler.handle(contact("contact.updated", 1, T2, "same"));

        assertThat(gemini.calls).isEqualTo(1);
        assertThat(repo.row("contact", 1).versionAt()).isEqualTo(T2);
    }

    // ------------------------------------------------------------------ tombstones

    @Test
    void deletedContactIsNotRecreatedByLateUpdate() {
        handler.handle(contactDeleted(1, T2, null));
        handler.handle(contact("contact.updated", 1, T1, "late"));

        assertThat(repo.row("contact", 1)).isNull();
        assertThat(gemini.calls).isZero();
    }

    @Test
    void updateAfterDeleteTimeIsApplied() {
        handler.handle(contactDeleted(1, T1, null));
        handler.handle(contact("contact.updated", 1, T2, "later"));

        assertThat(repo.row("contact", 1)).isNotNull();
    }

    @Test
    void ownerTombstoneBlocksEverything() {
        handler.handle(event("contact.owner_deleted", "user", OWNER, T2, "{\"ownerId\":%d}".formatted(OWNER)));
        handler.handle(contact("contact.created", 1, T1, "late"));
        handler.handle(interaction(10, 1, T1, "late"));

        assertThat(repo.rows).isEmpty();
        assertThat(gemini.calls).isZero();
        assertThat(repo.tombstone("owner", OWNER)).isPresent();
    }

    @Test
    void ownerDeletedRemovesAllRows() {
        handler.handle(contact("contact.created", 1, T1, "a"));
        handler.handle(interaction(10, 1, T1, "b"));
        handler.handle(event("contact.owner_deleted", "user", OWNER, T2, "{\"ownerId\":%d}".formatted(OWNER)));

        assertThat(repo.rows).isEmpty();
    }

    @Test
    void contactDeleteRemovesItsInteractionsAndTombstonesThem() {
        handler.handle(contact("contact.created", 1, T1, "a"));
        handler.handle(interaction(10, 1, T1, "Coffee"));

        handler.handle(contactDeleted(1, T2, null));

        assertThat(repo.rows).isEmpty();
        assertThat(repo.tombstone("contact", 1)).contains(new DocumentChunkRepository.Tombstone(T2, null));
        assertThat(repo.tombstone("interaction", 10)).contains(new DocumentChunkRepository.Tombstone(T2, null));
    }

    @Test
    void contactMergeMovesInteractions() {
        handler.handle(contact("contact.created", 1, T1, "a"));
        handler.handle(interaction(10, 1, T1, "Coffee"));

        handler.handle(contactDeleted(1, T2, 2L));

        assertThat(repo.row("contact", 1)).isNull();
        assertThat(repo.row("interaction", 10).metadata().get("contactId")).isEqualTo(2L);
        assertThat(repo.tombstone("contact", 1)).contains(new DocumentChunkRepository.Tombstone(T2, 2L));
        assertThat(repo.tombstone("interaction", 10)).isEmpty();
    }

    @Test
    void interactionOfDeletedContactIsDropped() {
        handler.handle(contactDeleted(1, T2, null));
        handler.handle(interaction(10, 1, T1, "replayed"));

        assertThat(repo.row("interaction", 10)).isNull();
        assertThat(gemini.calls).isZero();
    }

    @Test
    void interactionOfMergedContactMovesToSurvivor() {
        handler.handle(contactDeleted(1, T2, 2L));
        handler.handle(contactDeleted(2, T3, 3L));
        handler.handle(interaction(10, 1, T1, "replayed"));

        assertThat(repo.row("interaction", 10).metadata().get("contactId")).isEqualTo(3L);
    }

    @Test
    void interactionDeletedRemovesRowAndTombstones() {
        handler.handle(interaction(10, 1, T1, "Coffee"));
        handler.handle(event("interaction.deleted", "interaction", 10, T2,
                "{\"interactionId\":10,\"contactId\":1,\"ownerId\":%d}".formatted(OWNER)));
        handler.handle(interaction(10, 1, T1, "Coffee"));

        assertThat(repo.row("interaction", 10)).isNull();
        assertThat(repo.tombstone("interaction", 10)).contains(new DocumentChunkRepository.Tombstone(T2, null));
        assertThat(gemini.calls).isEqualTo(1);
    }

    // ------------------------------------------------------------------ edges

    @Test
    void blankNoteInteractionWritesNothing() {
        handler.handle(interaction(10, 1, T1, " "));

        assertThat(repo.rows).isEmpty();
        assertThat(gemini.calls).isZero();
    }

    @Test
    void unknownEventTypeIsIgnored() {
        handler.handle(event("contact.archived", "contact", 1, T1, "{\"contactId\":1,\"ownerId\":7}"));

        assertThat(repo.calls).isZero();
        assertThat(gemini.calls).isZero();
    }

    @Test
    void geminiFailurePropagatesAndWritesNothing() {
        gemini.failWith = new RuntimeException("429 Too Many Requests");

        assertThatThrownBy(() -> handler.handle(contact("contact.created", 1, T1, "a")))
                .hasMessageContaining("429");
        assertThat(repo.rows).isEmpty();
    }

    @Test
    void wrongDimensionVectorIsRejected() {
        gemini.size = 3;

        assertThatThrownBy(() -> handler.handle(contact("contact.created", 1, T1, "a")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(repo.rows).isEmpty();
    }
}
