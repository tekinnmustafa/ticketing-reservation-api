package com.example.ticketing.reservation;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param pendingTtl how long a reservation may stay PENDING before its seats are released
 * @param expiryCheckInterval pause between two searches for overdue reservations
 */
@Validated
@ConfigurationProperties("app.reservation")
public record ReservationProperties(@NotNull Duration pendingTtl, @NotNull Duration expiryCheckInterval) {}
