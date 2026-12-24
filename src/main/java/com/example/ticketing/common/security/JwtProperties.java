package com.example.ticketing.common.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param secret signing key; HS256 needs at least 256 bits, so the application refuses to start with a shorter one
 */
@Validated
@ConfigurationProperties("app.security.jwt")
public record JwtProperties(
        @NotBlank String issuer,
        @NotNull @Size(min = 32) String secret,
        @NotNull @DurationMin(seconds = 1) Duration accessTokenTtl,
        @NotNull @DurationMin(seconds = 1) Duration refreshTokenTtl) {}
