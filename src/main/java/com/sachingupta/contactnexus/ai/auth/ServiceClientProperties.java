package com.sachingupta.contactnexus.ai.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * ContactNexus-Service, which validates access tokens ({@code contactnexus.service.*}).
 *
 * @param baseUrl        e.g. {@code https://contactnexus-service.onrender.com}
 * @param connectTimeout TCP connect timeout
 * @param readTimeout    response timeout; long, because the Service may be waking up
 */
@Validated
@ConfigurationProperties("contactnexus.service")
public record ServiceClientProperties(
        @NotBlank String baseUrl,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout) {
}
