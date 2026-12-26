package com.example.ticketing.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final Instant STARTS_AT = Instant.parse("2030-06-01T18:00:00Z");
    private static final Instant BEFORE_START = STARTS_AT.minusSeconds(1);

    private final Event event =
            new Event(OWNER, "Concert", "Main Hall", STARTS_AT, STARTS_AT.plus(Duration.ofHours(2)), 100);

    @Test
    void isCreatedAsDraft() {
        assertThat(event.isPublished()).isFalse();
    }

    @Test
    void canBePublishedBeforeItStarts() {
        event.publish(BEFORE_START);

        assertThat(event.isPublished()).isTrue();
    }

    @Test
    void cannotBePublishedTwice() {
        event.publish(BEFORE_START);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.publish(BEFORE_START))
                .returns(ErrorCode.EVENT_ALREADY_PUBLISHED, ConflictException::getCode);
    }

    @Test
    void cannotBePublishedFromTheMomentItStarts() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.publish(STARTS_AT))
                .returns(ErrorCode.EVENT_ALREADY_STARTED, ConflictException::getCode);
        assertThat(event.isPublished()).isFalse();
    }

    @Test
    void aPublishedEventCannotBeChangedFromTheMomentItStarts() {
        Instant newEnd = STARTS_AT.plusSeconds(1);
        event.publish(BEFORE_START);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.update("New", "New", STARTS_AT, newEnd, STARTS_AT))
                .returns(ErrorCode.EVENT_ALREADY_STARTED, ConflictException::getCode);
        assertThat(event.getTitle()).isEqualTo("Concert");
    }

    /** Otherwise it could never be published any more. */
    @Test
    void aDraftCanBeMovedEvenIfItsStartHasPassed() {
        Instant newStart = STARTS_AT.plus(Duration.ofDays(7));

        event.update("Concert", "Main Hall", newStart, newStart.plusSeconds(1), STARTS_AT);
        event.publish(STARTS_AT);

        assertThat(event.isPublished()).isTrue();
    }

    @Test
    void rejectsAnOutdatedVersion() {
        event.requireVersion(0);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireVersion(1))
                .returns(ErrorCode.VERSION_CONFLICT, ConflictException::getCode);
    }

    @Test
    void isBookableOnlyBetweenPublicationAndStart() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireBookable(BEFORE_START))
                .returns(ErrorCode.EVENT_NOT_PUBLISHED, ConflictException::getCode);

        event.publish(BEFORE_START);

        event.requireBookable(BEFORE_START);
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireBookable(STARTS_AT))
                .returns(ErrorCode.EVENT_ALREADY_STARTED, ConflictException::getCode);
    }

    @Test
    void sellsExactlyItsCapacity() {
        event.requireFreeSeats(98, 2);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireFreeSeats(98, 3))
                .returns(ErrorCode.INSUFFICIENT_SEATS, ConflictException::getCode)
                .withMessageContaining("2 left");
    }

    @Test
    void requestsForHugeNumbersOfSeatsDoNotOverflow() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireFreeSeats(100, Integer.MAX_VALUE));
    }

    @Test
    void customersCanTakeSeatsUpToTheLimit() {
        event.limitSeatsPerCustomer(4);

        event.requireWithinCustomerLimit(3, 1);
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireWithinCustomerLimit(3, 2))
                .returns(ErrorCode.CUSTOMER_SEAT_LIMIT_EXCEEDED, ConflictException::getCode);
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireWithinCustomerLimit(1, Integer.MAX_VALUE));
    }

    @Test
    void customersCanTakeAnyNumberOfSeatsWithoutALimit() {
        event.limitSeatsPerCustomer(4);
        event.limitSeatsPerCustomer(null);

        assertThatNoException().isThrownBy(() -> event.requireWithinCustomerLimit(100, 100));
    }

    @Test
    void capacityCanShrinkToTheOccupiedSeatsButNotBelow() {
        event.changeCapacity(40, 40);
        assertThat(event.getCapacity()).isEqualTo(40);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.changeCapacity(39, 40))
                .returns(ErrorCode.CAPACITY_BELOW_OCCUPIED_SEATS, ConflictException::getCode);
        assertThat(event.getCapacity()).isEqualTo(40);
    }
}
