package com.example.ticketing.reservation;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID eventId;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(nullable = false, updatable = false)
    private int seats;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Reservation() {
        // Required by JPA
    }

    /** Creates a PENDING reservation, which already occupies its seats. */
    public Reservation(UUID eventId, UUID userId, int seats, Instant createdAt) {
        this.eventId = eventId;
        this.userId = userId;
        this.seats = seats;
        this.createdAt = createdAt;
        this.status = ReservationStatus.PENDING;
    }

    /**
     * Confirms the reservation. Confirming twice is a harmless no-op, so clients can retry safely.
     *
     * @param pendingTtl how long after its creation a reservation can be confirmed
     * @return whether the status changed
     */
    public boolean confirm(Instant now, Duration pendingTtl) {
        if (status == ReservationStatus.CANCELLED) {
            throw new ConflictException(
                    ErrorCode.INVALID_RESERVATION_STATE, "A cancelled reservation cannot be confirmed");
        }
        if (status == ReservationStatus.PENDING && !now.isBefore(createdAt.plus(pendingTtl))) {
            throw new ConflictException(
                    ErrorCode.INVALID_RESERVATION_STATE, "The reservation was not confirmed in time");
        }
        return changeStatusTo(ReservationStatus.CONFIRMED);
    }

    /**
     * Cancels the reservation and frees its seats. Cancelling twice is a harmless no-op.
     *
     * @return whether the status changed
     */
    public boolean cancel() {
        return changeStatusTo(ReservationStatus.CANCELLED);
    }

    private boolean changeStatusTo(ReservationStatus target) {
        if (status == target) {
            return false;
        }
        this.status = target;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getUserId() {
        return userId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public int getSeats() {
        return seats;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
