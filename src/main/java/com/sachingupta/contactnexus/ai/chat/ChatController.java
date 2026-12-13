package com.sachingupta.contactnexus.ai.chat;

import com.sachingupta.contactnexus.ai.auth.VerifiedUser;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The assistant, with memory: each user has one ongoing conversation, and its
 * newest messages go back to the model with every question, so follow-ups work.
 */
@Slf4j
@RestController
public class ChatController {

    static final String SYSTEM_PROMPT = """
            You are the ContactNexus assistant, inside an app where people keep their contacts, \
            interactions and reminders. You can't see the user's contacts yet, so don't invent any; \
            say so if asked. Answer briefly and plainly.""";

    /** Messages of history sent with each question. */
    static final int HISTORY_MESSAGES = 20;
    /** Character budget for that history; the oldest messages are dropped first, keeping the prompt small. */
    static final int HISTORY_CHARS = 12_000;
    /** Messages returned by GET /history (the repository keeps this many per user). */
    static final int HISTORY_PAGE = 100;

    private final ChatModel chatModel;
    private final ChatHistoryRepository history;

    public ChatController(ChatModel chatModel, ChatHistoryRepository history) {
        this.chatModel = chatModel;
        this.history = history;
    }

    public record ChatHistoryResponse(List<ChatHistoryRepository.ChatTurn> messages) {
    }

    @PostMapping("/api/v1/chat")
    public ChatReply chat(@Valid @RequestBody ChatMessageRequest body, VerifiedUser user) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_PROMPT));
        messages.addAll(recentHistory(user.userId()));
        messages.add(new UserMessage(body.message()));

        ChatResponse response;
        try {
            response = chatModel.call(new Prompt(messages));
        } catch (RuntimeException e) {
            throw new ModelUnavailableException("Chat model call failed", e);
        }
        Generation result = response == null ? null : response.getResult();
        if (result == null || result.getOutput() == null || result.getOutput().getText() == null) {
            throw new ModelUnavailableException("Chat model returned no answer", null);
        }
        String reply = result.getOutput().getText();
        try {
            history.saveExchange(user.userId(), body.message(), reply);
        } catch (DataAccessException e) {
            // Memory is best-effort: the user still gets the answer.
            log.warn("Could not save chat history for user {}", user.userId(), e);
        }
        return new ChatReply(reply);
    }

    @GetMapping("/api/v1/chat/history")
    public ChatHistoryResponse history(VerifiedUser user) {
        return new ChatHistoryResponse(history.recent(user.userId(), HISTORY_PAGE));
    }

    @DeleteMapping("/api/v1/chat/history")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearHistory(VerifiedUser user) {
        history.clear(user.userId());
    }

    /** The newest messages that fit the character budget, oldest first; empty if the store is down. */
    private List<Message> recentHistory(long userId) {
        List<ChatHistoryRepository.ChatTurn> turns;
        try {
            turns = history.recent(userId, HISTORY_MESSAGES);
        } catch (DataAccessException e) {
            log.warn("Could not load chat history for user {}; answering without it", userId, e);
            return List.of();
        }
        List<Message> kept = new ArrayList<>();
        int chars = 0;
        for (int i = turns.size() - 1; i >= 0; i--) {
            ChatHistoryRepository.ChatTurn t = turns.get(i);
            chars += t.content().length();
            if (chars > HISTORY_CHARS) break;
            kept.add(ChatHistoryRepository.ASSISTANT.equals(t.role())
                    ? new AssistantMessage(t.content())
                    : new UserMessage(t.content()));
        }
        Collections.reverse(kept);
        return kept;
    }
}
