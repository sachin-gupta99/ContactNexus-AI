package com.sachingupta.contactnexus.ai.chat;

import com.sachingupta.contactnexus.ai.auth.VerifiedUser;
import jakarta.validation.Valid;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The chatbot. For now a plain Groq reply; retrieval over the user's contacts
 * (document_chunk, filtered on {@code user.userId()}) and tools come next.
 */
@RestController
public class ChatController {

    static final String SYSTEM_PROMPT = """
            You are the ContactNexus assistant, inside an app where people keep their contacts, \
            interactions and reminders. You can't see the user's contacts yet, so don't invent any; \
            say so if asked. Answer briefly and plainly.""";

    private final ChatModel chatModel;

    public ChatController(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /** {@code user} comes from TokenVerificationFilter; its presence means the call is authenticated. */
    @PostMapping("/api/v1/chat")
    public ChatReply chat(@Valid @RequestBody ChatMessageRequest body, VerifiedUser user) {
        Prompt prompt = new Prompt(List.of(new SystemMessage(SYSTEM_PROMPT), new UserMessage(body.message())));
        ChatResponse response;
        try {
            response = chatModel.call(prompt);
        } catch (RuntimeException e) {
            throw new ModelUnavailableException("Chat model call failed", e);
        }
        Generation result = response == null ? null : response.getResult();
        if (result == null || result.getOutput() == null || result.getOutput().getText() == null) {
            throw new ModelUnavailableException("Chat model returned no answer", null);
        }
        return new ChatReply(result.getOutput().getText());
    }
}
