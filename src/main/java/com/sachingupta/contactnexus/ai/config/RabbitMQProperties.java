package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * RabbitMQ connection ({@code rabbitmq.*}).
 *
 * @param uri name of the SSM parameter holding the AMQP URI
 *            ({@code amqps://user:password@host/vhost}), not the URI itself
 */
@Validated
@ConfigurationProperties("rabbitmq")
public record RabbitMQProperties(@NotBlank String uri) {
}
