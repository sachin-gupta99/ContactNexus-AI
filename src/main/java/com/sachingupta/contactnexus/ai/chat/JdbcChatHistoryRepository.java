package com.sachingupta.contactnexus.ai.chat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
public class JdbcChatHistoryRepository implements ChatHistoryRepository {

    private static final String INSERT = "INSERT INTO chat_message (owner_id, role, content) VALUES (?, ?, ?)";

    private final JdbcTemplate jdbc;
    private final int keep;

    /** @param keep messages kept per owner; older ones are deleted on each save */
    public JdbcChatHistoryRepository(JdbcTemplate jdbc, @Value("${app.chat.history.keep:100}") int keep) {
        this.jdbc = jdbc;
        this.keep = keep;
    }

    @Override
    public List<ChatTurn> recent(long ownerId, int limit) {
        return jdbc.query("""
                        SELECT role, content, created_at FROM (
                            SELECT id, role, content, created_at FROM chat_message
                            WHERE owner_id = ? ORDER BY id DESC LIMIT ?
                        ) newest ORDER BY id""",
                (rs, n) -> new ChatTurn(rs.getString(1), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant()),
                ownerId, limit);
    }

    @Override
    @Transactional
    public void saveExchange(long ownerId, String userText, String assistantText) {
        jdbc.update(INSERT, ownerId, USER, userText);
        jdbc.update(INSERT, ownerId, ASSISTANT, assistantText);
        jdbc.update("""
                        DELETE FROM chat_message WHERE owner_id = ? AND id NOT IN (
                            SELECT id FROM chat_message WHERE owner_id = ? ORDER BY id DESC LIMIT ?)""",
                ownerId, ownerId, keep);
    }

    @Override
    public void clear(long ownerId) {
        jdbc.update("DELETE FROM chat_message WHERE owner_id = ?", ownerId);
    }
}
