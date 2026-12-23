package com.example.ticketing.common.ratelimit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(@NotNull @Valid Limit authentication, @NotNull @Valid Limit reservation) {

    /** Allows {@code requests} at once; used ones come back evenly over the {@code period}. */
    public record Limit(@Positive int requests, @NotNull @DurationMin(seconds = 1) Duration period) {}

    Limit limitFor(RateLimitPolicy policy) {
        return switch (policy) {
            case AUTHENTICATION -> authentication;
            case RESERVATION -> reservation;
        };
    }

    Duration longestPeriod() {
        return authentication.period().compareTo(reservation.period()) > 0
                ? authentication.period()
                : reservation.period();
    }
}
