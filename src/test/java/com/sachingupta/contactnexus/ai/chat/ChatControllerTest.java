package com.sachingupta.contactnexus.ai.chat;

import com.sachingupta.contactnexus.ai.auth.TokenVerifier;
import com.sachingupta.contactnexus.ai.auth.VerifiedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChatController.class)
class ChatControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ChatModel chatModel;

    @MockitoBean
    TokenVerifier tokenVerifier;

    @MockitoBean
    ChatHistoryRepository history;

    private static ChatHistoryRepository.ChatTurn turn(String role, String content) {
        return new ChatHistoryRepository.ChatTurn(role, content, Instant.parse("2026-12-13T10:00:00Z"));
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private List<Message> sentMessages() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        return prompt.getValue().getInstructions();
    }

    @BeforeEach
    void validToken() {
        when(tokenVerifier.verify("good")).thenReturn(new VerifiedUser(7, "ann@example.com", "Ann"));
    }

    @Test
    void repliesWithModelOutput() throws Exception {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Hi Ann")))));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"reply\":\"Hi Ann\"}", true));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        List<Message> messages = prompt.getValue().getInstructions();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(1).getText()).isEqualTo("hello");
    }

    @Test
    void savesTheExchangeAfterAReply() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("Hi Ann"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"  hello \"}"))
                .andExpect(status().isOk());

        verify(history).saveExchange(7, "hello", "Hi Ann");
    }

    @Test
    void sendsRecentHistoryBetweenSystemPromptAndQuestion() throws Exception {
        when(history.recent(7, ChatController.HISTORY_MESSAGES)).thenReturn(List.of(
                turn("user", "who is Ravi?"), turn("assistant", "A friend from Pune.")));
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("ravi@example.com"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"and his email?\"}"))
                .andExpect(status().isOk());

        List<Message> messages = sentMessages();
        assertThat(messages).hasSize(4);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(1).getText()).isEqualTo("who is Ravi?");
        assertThat(messages.get(2)).isInstanceOf(AssistantMessage.class);
        assertThat(messages.get(2).getText()).isEqualTo("A friend from Pune.");
        assertThat(messages.get(3).getText()).isEqualTo("and his email?");
    }

    @Test
    void dropsTheOldestHistoryOverTheCharacterBudget() throws Exception {
        when(history.recent(7, ChatController.HISTORY_MESSAGES)).thenReturn(List.of(
                turn("user", "x".repeat(ChatController.HISTORY_CHARS)),
                turn("assistant", "old reply"),
                turn("user", "recent question"),
                turn("assistant", "recent reply")));
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("ok"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"next\"}"))
                .andExpect(status().isOk());

        assertThat(sentMessages()).extracting(Message::getText)
                .containsExactly(ChatController.SYSTEM_PROMPT, "old reply", "recent question", "recent reply", "next");
    }

    @Test
    void modelFailureSavesNothing() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("Groq 429 Too Many Requests"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isServiceUnavailable());

        verify(history, never()).saveExchange(anyLong(), anyString(), anyString());
    }

    @Test
    void historyStoreDownStillAnswers() throws Exception {
        when(history.recent(anyLong(), eq(ChatController.HISTORY_MESSAGES)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
                .when(history).saveExchange(anyLong(), anyString(), anyString());
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("Hi Ann"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"reply\":\"Hi Ann\"}", true));
    }

    @Test
    void historyReturnsTheConversationOldestFirst() throws Exception {
        when(history.recent(7, ChatController.HISTORY_PAGE)).thenReturn(List.of(
                turn("user", "hello"), turn("assistant", "Hi Ann")));

        mvc.perform(get("/api/v1/chat/history").header("Authorization", "Bearer good"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"messages":[
                          {"role":"user","content":"hello","createdAt":"2026-12-13T10:00:00Z"},
                          {"role":"assistant","content":"Hi Ann","createdAt":"2026-12-13T10:00:00Z"}]}""", true));
    }

    @Test
    void deletingHistoryClearsOnlyThisUser() throws Exception {
        mvc.perform(delete("/api/v1/chat/history").header("Authorization", "Bearer good"))
                .andExpect(status().isNoContent());

        verify(history).clear(7);
    }

    @Test
    void historyWithoutTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/chat/history")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/chat/history")).andExpect(status().isUnauthorized());

        verifyNoInteractions(history);
    }

    @Test
    void modelFailureIs503ModelUnavailable() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("Groq 429 Too Many Requests"));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"error\":\"model_unavailable\"}", true));
    }

    @Test
    void emptyModelResultIs503ModelUnavailable() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of()));

        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"error\":\"model_unavailable\"}", true));
    }

    @Test
    void withoutTokenIs401AndModelNotCalled() throws Exception {
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json("{\"error\":\"missing_token\"}", true));

        verifyNoInteractions(chatModel, history);
    }

    static Stream<String> invalidBodies() {
        return Stream.of(
                "{\"message\":\"   \"}",
                "{\"message\":\"" + "a".repeat(4001) + "\"}",
                "{}",
                "not json");
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void invalidBodyIs400AndModelNotCalled(String body) throws Exception {
        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"error\":\"invalid_request\"}", true));

        verifyNoInteractions(chatModel);
    }
}
