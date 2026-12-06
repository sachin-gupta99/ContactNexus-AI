package com.sachingupta.contactnexus.ai.config;

import com.google.genai.Client;
import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Gemini text embedding model, built from the key in Parameter Store.
 *
 * <p>Spring AI's embedding auto-configuration is off ({@code spring.ai.model.embedding=none}),
 * so this is the only EmbeddingModel. Documents are embedded with the
 * RETRIEVAL_DOCUMENT task type; queries will use RETRIEVAL_QUERY. See
 * {@link GeminiEmbeddingModel} for why Spring AI's own Gemini model isn't used.
 *
 * <p>Nothing here retries: the RabbitMQ listener already retries a failed event 3
 * times and then dead-letters it.
 */
@Configuration
@EnableConfigurationProperties(GeminiProperties.class)
public class EmbeddingModelConfig {

    static final String DOCUMENT_TASK_TYPE = "RETRIEVAL_DOCUMENT";

    @Bean
    public GeminiEmbeddingModel embeddingModel(GeminiProperties gemini, ParameterStoreService parameterStore) {
        Client client = Client.builder()
                .apiKey(parameterStore.getParameterValue(gemini.apiKey()))
                .build();
        return new GeminiEmbeddingModel(client.models::embedContent,
                gemini.embeddingModel(), gemini.dimensions(), DOCUMENT_TASK_TYPE);
    }
}
