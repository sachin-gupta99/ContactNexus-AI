package com.sachingupta.contactnexus.ai.chat;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The chat history SQL against real PostgreSQL 16 (V3 only: V1 needs pgvector). */
class JdbcChatHistoryRepositoryTest {

    private static EmbeddedPostgres postgres;
    private static JdbcTemplate jdbc;

    private final JdbcChatHistoryRepository repo = new JdbcChatHistoryRepository(jdbc, 4);

    @BeforeAll
    static void start() throws Exception {
        postgres = EmbeddedPostgres.start();
        try (Connection c = postgres.getPostgresDatabase().getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V3__chat_message.sql"));
        }
        jdbc = new JdbcTemplate(postgres.getPostgresDatabase());
    }

    @AfterAll
    static void stop() throws Exception {
        postgres.close();
    }

    @BeforeEach
    void empty() {
        jdbc.update("DELETE FROM chat_message");
    }

    private static List<String> texts(List<ChatHistoryRepository.ChatTurn> turns) {
        return turns.stream().map(t -> t.role() + ":" + t.content()).toList();
    }

    @Test
    void savedExchangeComesBackOldestFirst() {
        repo.saveExchange(7, "hello", "Hi Ann");

        List<ChatHistoryRepository.ChatTurn> turns = repo.recent(7, 10);
        assertThat(texts(turns)).containsExactly("user:hello", "assistant:Hi Ann");
        assertThat(turns.get(0).createdAt()).isBeforeOrEqualTo(turns.get(1).createdAt());
    }

    @Test
    void recentReturnsOnlyTheNewestMessages() {
        repo.saveExchange(7, "q1", "a1");
        repo.saveExchange(7, "q2", "a2");

        assertThat(texts(repo.recent(7, 3))).containsExactly("assistant:a1", "user:q2", "assistant:a2");
    }

    @Test
    void ownersAreIsolated() {
        repo.saveExchange(7, "mine", "ok");
        repo.saveExchange(8, "theirs", "ok");

        assertThat(texts(repo.recent(7, 10))).containsExactly("user:mine", "assistant:ok");
    }

    @Test
    void clearRemovesOnlyThatOwner() {
        repo.saveExchange(7, "mine", "ok");
        repo.saveExchange(8, "theirs", "ok");

        repo.clear(7);

        assertThat(repo.recent(7, 10)).isEmpty();
        assertThat(repo.recent(8, 10)).hasSize(2);
    }

    @Test
    void keepsOnlyTheNewestMessagesPerOwner() {
        repo.saveExchange(7, "q1", "a1");
        repo.saveExchange(7, "q2", "a2");
        repo.saveExchange(7, "q3", "a3");
        repo.saveExchange(8, "other", "ok");

        assertThat(texts(repo.recent(7, 10))).containsExactly("user:q2", "assistant:a2", "user:q3", "assistant:a3");
        assertThat(repo.recent(8, 10)).hasSize(2);
    }

    @Test
    void rejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO chat_message (owner_id, role, content) VALUES (7, 'system', 'x')"))
                .hasMessageContaining("chk_chat_message_role");
    }
}
