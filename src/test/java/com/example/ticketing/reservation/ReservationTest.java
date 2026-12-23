package com.example.ticketing.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReservationTest {

    private static final Instant CREATED_AT = Instant.parse("2030-01-01T00:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(15);

    private final Reservation reservation = new Reservation(UUID.randomUUID(), UUID.randomUUID(), 2, CREATED_AT);

    @Test
    void startsAsPending() {
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PENDING);
    }

    @Test
    void confirmingTwiceChangesTheStatusOnlyOnce() {
        assertThat(reservation.confirm(CREATED_AT, TTL)).isTrue();
        assertThat(reservation.confirm(CREATED_AT, TTL)).isFalse();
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
        reservation.confirm(CREATED_AT, TTL);

        assertThat(reservation.cancel()).isTrue();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void cancelledReservationCannotBeConfirmed() {
        reservation.cancel();

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> reservation.confirm(CREATED_AT, TTL))
                .returns(ErrorCode.INVALID_RESERVATION_STATE, ConflictException::getCode);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void canBeConfirmedUntilTheTimeIsUp() {
        Instant deadline = CREATED_AT.plus(TTL);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> reservation.confirm(deadline, TTL))
                .returns(ErrorCode.INVALID_RESERVATION_STATE, ConflictException::getCode);
        assertThat(reservation.confirm(deadline.minusNanos(1), TTL)).isTrue();
    }

    @Test
    void repeatingAConfirmationWorksAtAnyTime() {
        reservation.confirm(CREATED_AT, TTL);

        assertThat(reservation.confirm(CREATED_AT.plus(Duration.ofDays(30)), TTL)).isFalse();
    }
}
