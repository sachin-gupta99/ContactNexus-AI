package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Groq settings ({@code groq.*}).
 *
 * @param apiKey      name of the SSM parameter holding the key, not the key itself
 * @param baseUrl     Groq's OpenAI-compatible endpoint
 * @param chatModel   Groq model id
 * @param temperature sampling temperature
 */
@Validated
@ConfigurationProperties("groq")
public record GroqProperties(
        @NotBlank String apiKey,
        @NotBlank String baseUrl,
        @NotBlank String chatModel,
        @NotNull Double temperature) {
}
