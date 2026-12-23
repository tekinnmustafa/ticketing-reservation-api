package com.example.ticketing.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReservationTest {

    private final Reservation reservation =
            new Reservation(UUID.randomUUID(), UUID.randomUUID(), 2, Instant.parse("2030-01-01T00:00:00Z"));

    @Test
    void startsAsPending() {
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PENDING);
    }

    @Test
    void confirmingTwiceChangesTheStatusOnlyOnce() {
        assertThat(reservation.confirm()).isTrue();
        assertThat(reservation.confirm()).isFalse();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void cancellingTwiceChangesTheStatusOnlyOnce() {
        assertThat(reservation.cancel()).isTrue();
        assertThat(reservation.cancel()).isFalse();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void confirmedReservationCanBeCancelled() {
        reservation.confirm();

        assertThat(reservation.cancel()).isTrue();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void cancelledReservationCannotBeConfirmed() {
        reservation.cancel();

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(reservation::confirm)
                .returns(ErrorCode.INVALID_RESERVATION_STATE, ConflictException::getCode);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }
}
