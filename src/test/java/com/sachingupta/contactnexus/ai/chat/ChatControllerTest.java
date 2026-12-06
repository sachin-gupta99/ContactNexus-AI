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

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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

        verifyNoInteractions(chatModel);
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
