package com.example.ticketing.idempotency;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param ttl how long the response of a request is remembered */
@Validated
@ConfigurationProperties("app.idempotency")
public record IdempotencyProperties(@NotNull @DurationMin(seconds = 1) Duration ttl) {}
