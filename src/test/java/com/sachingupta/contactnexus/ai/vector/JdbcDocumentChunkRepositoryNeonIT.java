package com.sachingupta.contactnexus.ai.vector;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The repository's SQL against real Postgres + pgvector. Zonky has no pgvector and
 * Docker isn't available, so this runs only when pointed at a THROWAWAY Neon
 * branch (never production):
 * NEON_TEST_URL=jdbc:postgresql://...  NEON_TEST_USER=...  NEON_TEST_PASSWORD=...
 */
@EnabledIfEnvironmentVariable(named = "NEON_TEST_URL", matches = ".+")
class JdbcDocumentChunkRepositoryNeonIT {

    private static JdbcTemplate jdbc;
    private static JdbcDocumentChunkRepository repo;

    private final long owner = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    private final Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
    private final Instant t2 = Instant.parse("2026-12-02T10:00:00Z");

    @BeforeAll
    static void connect() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                System.getenv("NEON_TEST_URL"), System.getenv("NEON_TEST_USER"), System.getenv("NEON_TEST_PASSWORD"));
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);
        repo = new JdbcDocumentChunkRepository(jdbc, JsonMapper.builder().build());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM document_chunk WHERE owner_id = ?", owner);
        jdbc.update("DELETE FROM deleted_source WHERE owner_id = ?", owner);
    }

    private Chunk chunk(String type, long id, String text, String hash, Long contactId) {
        Map<String, Object> meta = new LinkedHashMap<>();
        if (contactId != null) meta.put("contactId", contactId);
        meta.put("contentHash", hash);
        return new Chunk(owner, type, id, text, meta);
    }

    private static float[] vector(float first) {
        float[] v = new float[1024];
        v[0] = first;
        return v;
    }

    private long id() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }

    @Test
    void upsertThenFindReturnsVersionAndHash() {
        long id = id();
        repo.upsert(chunk("contact", id, "Contact: A", "h1", null), vector(1), t1);

        assertThat(repo.find("contact", id)).contains(new DocumentChunkRepository.ChunkState(t1, "h1"));
    }

    @Test
    void olderUpsertDoesNotOverwrite() {
        long id = id();
        repo.upsert(chunk("contact", id, "Contact: new", "h2", null), vector(2), t2);
        repo.upsert(chunk("contact", id, "Contact: old", "h1", null), vector(1), t1);

        assertThat(repo.find("contact", id)).contains(new DocumentChunkRepository.ChunkState(t2, "h2"));
        assertThat(jdbc.queryForObject("SELECT content FROM document_chunk WHERE source_type = 'contact' AND source_id = ?",
                String.class, id)).isEqualTo("Contact: new");
    }

    @Test
    void touchAdvancesVersionWithoutChangingEmbedding() {
        long id = id();
        repo.upsert(chunk("contact", id, "Contact: A", "h1", null), vector(1), t1);
        repo.touch("contact", id, Map.of("contentHash", "h1", "name", "A"), t2);

        assertThat(repo.find("contact", id)).contains(new DocumentChunkRepository.ChunkState(t2, "h1"));
        assertThat(jdbc.queryForObject(
                "SELECT (embedding::real[])[1] FROM document_chunk WHERE source_type = 'contact' AND source_id = ?",
                Float.class, id)).isEqualTo(1f);
        assertThat(jdbc.queryForObject(
                "SELECT metadata->>'name' FROM document_chunk WHERE source_type = 'contact' AND source_id = ?",
                String.class, id)).isEqualTo("A");
    }

    @Test
    void moveInteractionsRewritesContactId() {
        long interaction = id();
        repo.upsert(chunk("interaction", interaction, "Call: hi", "h", 5L), vector(1), t1);
        assertThat(repo.interactionIdsOfContact(owner, 5)).containsExactly(interaction);

        repo.moveInteractions(owner, 5, 9);

        assertThat(repo.interactionIdsOfContact(owner, 5)).isEmpty();
        assertThat(repo.interactionIdsOfContact(owner, 9)).containsExactly(interaction);
    }

    @Test
    void deleteOwnerRemovesOnlyThatOwner() {
        long mine = id();
        long other = id();
        repo.upsert(chunk("contact", mine, "Contact: mine", "h", null), vector(1), t1);
        repo.upsert(new Chunk(owner + 1, "contact", other, "Contact: theirs", Map.of("contentHash", "h")), vector(1), t1);
        try {
            repo.deleteOwner(owner);

            assertThat(repo.find("contact", mine)).isEmpty();
            assertThat(repo.find("contact", other)).isPresent();
        } finally {
            repo.deleteOwner(owner + 1);
        }
    }

    @Test
    void tombstoneKeepsLaterDeletedAt() {
        long id = id();
        repo.addTombstone("contact", id, owner, t2, 9L);
        repo.addTombstone("contact", id, owner, t1, null);

        assertThat(repo.tombstone("contact", id)).contains(new DocumentChunkRepository.Tombstone(t2, 9L));
        assertThat(repo.tombstone("contact", id + 1)).isEmpty();
    }
}
