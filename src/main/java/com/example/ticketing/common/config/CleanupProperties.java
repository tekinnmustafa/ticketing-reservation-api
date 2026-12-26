package com.example.ticketing.common.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param cleanupInterval pause between two deletions of expired idempotency keys and refresh tokens */
@Validated
@ConfigurationProperties("app")
public record CleanupProperties(@NotNull @DurationMin(seconds = 1) Duration cleanupInterval) {}
