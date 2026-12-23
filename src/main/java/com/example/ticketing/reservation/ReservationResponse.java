package com.example.ticketing.reservation;

import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(
        UUID id, UUID eventId, UUID userId, ReservationStatus status, int seats, Instant createdAt) {

    static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getEventId(),
                reservation.getUserId(),
                reservation.getStatus(),
                reservation.getSeats(),
                reservation.getCreatedAt());
    }
}
