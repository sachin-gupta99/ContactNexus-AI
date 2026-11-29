package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Exchange and queue names ({@code app.messaging.*}). The exchanges are shared
 * with ContactNexus-Service, which publishes contact change events; the queues
 * belong to this service.
 */
@Validated
@ConfigurationProperties("app.messaging")
public record MessagingProperties(
        @NotBlank String exchange,
        @NotBlank String contactChangesQueue,
        @NotBlank String contactChangesRoutingKey,
        @NotBlank String deadLetterExchange,
        @NotBlank String contactChangesDlq) {
}
