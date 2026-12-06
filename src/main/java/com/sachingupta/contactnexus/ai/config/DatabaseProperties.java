package com.sachingupta.contactnexus.ai.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The AI service's own Postgres database ({@code database.*}). Every value is the
 * name of an SSM parameter, not the value itself.
 *
 * @param url       pooled JDBC URL (Neon's {@code -pooler} host), used by the app
 * @param directUrl direct JDBC URL, used by Flyway: its Postgres lock is a session
 *                  advisory lock, which a transaction-mode pooler can't hold
 * @param username  database role
 * @param password  that role's password
 */
@Validated
@ConfigurationProperties("database")
public record DatabaseProperties(
        @NotBlank String url,
        @NotBlank String directUrl,
        @NotBlank String username,
        @NotBlank String password) {
}
