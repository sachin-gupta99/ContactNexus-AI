package com.sachingupta.contactnexus.ai.config;

import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Groq chat model, built from the key in Parameter Store.
 *
 * <p>Spring AI's own chat auto-configuration is off ({@code spring.ai.model.chat=none}),
 * so this is the only ChatModel. Groq speaks the OpenAI API, so it is Spring AI's
 * OpenAI chat model pointed at Groq's base URL. In Spring AI 2.0 the model builds its
 * OpenAI SDK client from the options' base URL and key.
 */
@Configuration
@EnableConfigurationProperties(GroqProperties.class)
public class ChatModelConfig {

    @Bean
    public OpenAiChatModel chatModel(GroqProperties groq,
                                     ParameterStoreService parameterStore,
                                     ObjectProvider<ToolCallingManager> toolCallingManager,
                                     ObjectProvider<ObservationRegistry> observationRegistry) {
        String apiKey = parameterStore.getParameterValue(groq.apiKey());
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(groq.baseUrl())
                .apiKey(apiKey)
                .model(groq.chatModel())
                .temperature(groq.temperature())
                .build();

        OpenAiChatModel.Builder builder = OpenAiChatModel.builder().options(options);
        toolCallingManager.ifAvailable(builder::toolCallingManager);
        observationRegistry.ifAvailable(builder::observationRegistry);
        return builder.build();
    }
}
