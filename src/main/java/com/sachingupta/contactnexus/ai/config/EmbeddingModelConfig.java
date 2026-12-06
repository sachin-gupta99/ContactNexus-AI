package com.sachingupta.contactnexus.ai.config;

import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

/**
 * Gemini text embedding model, built from the key in Parameter Store.
 *
 * <p>Spring AI's embedding auto-configuration is off ({@code spring.ai.model.embedding=none}),
 * so this is the only EmbeddingModel. Documents are embedded with the
 * RETRIEVAL_DOCUMENT task type; queries will use RETRIEVAL_QUERY.
 * https://ai.google.dev/gemini-api/docs/embeddings
 */
@Configuration
@EnableConfigurationProperties(GeminiProperties.class)
public class EmbeddingModelConfig {

    @Bean
    public GoogleGenAiTextEmbeddingModel embeddingModel(GeminiProperties gemini, ParameterStoreService parameterStore) {
        GoogleGenAiEmbeddingConnectionDetails details = GoogleGenAiEmbeddingConnectionDetails.builder()
                .apiKey(parameterStore.getParameterValue(gemini.apiKey()))
                .build();
        GoogleGenAiTextEmbeddingOptions options = GoogleGenAiTextEmbeddingOptions.builder()
                .model(gemini.embeddingModel())
                .dimensions(gemini.dimensions())
                .taskType(GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_DOCUMENT)
                .build();
        // No retries here: the RabbitMQ listener already retries a failed event 3
        // times and then dead-letters it. Spring AI's default template would retry
        // up to 10 times with backoff into minutes, stalling the single consumer.
        return new GoogleGenAiTextEmbeddingModel(details, options, new RetryTemplate(RetryPolicy.withMaxRetries(0)));
    }
}
