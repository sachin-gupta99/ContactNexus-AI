package com.sachingupta.contactnexus.ai.chat;

import java.time.Instant;
import java.util.List;

/** Each user's single ongoing conversation with the assistant (chat_message). */
public interface ChatHistoryRepository {

    String USER = "user";
    String ASSISTANT = "assistant";

    record ChatTurn(String role, String content, Instant createdAt) {
    }

    /** The newest {@code limit} messages, oldest first. */
    List<ChatTurn> recent(long ownerId, int limit);

    /** Stores a question and its reply together, then trims the owner's history to the newest messages. */
    void saveExchange(long ownerId, String userText, String assistantText);

    void clear(long ownerId);
}
