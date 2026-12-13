package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Gemini embedding settings. {@code apiKey} is the NAME of the SSM parameter that
 * holds the key, not the key. {@code dimensions} must match document_chunk's
 * {@code vector(1024)} column.
 */
@Validated
@ConfigurationProperties("gemini")
public record GeminiProperties(
        @NotBlank String apiKey,
        @NotBlank String embeddingModel,
        @NotNull @Min(128) @Max(3072) Integer dimensions) {
}
