package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Exchange and queue names ({@code app.messaging.*}). The events exchange is
 * owned by ContactNexus-Service (Debezium publishes its outbox rows there, with
 * routing key = event type); the queues and bindings belong to this service.
 */
@Validated
@ConfigurationProperties("app.messaging")
public record MessagingProperties(
        @NotBlank String exchange,
        @NotBlank String contactChangesQueue,
        @NotEmpty List<@NotBlank String> contactChangesRoutingKeys,
        @NotBlank String deadLetterExchange,
        @NotBlank String contactChangesDlq) {
}
