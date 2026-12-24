package com.example.ticketing.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.awaitility.Awaitility.await;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.event.Event;
import com.example.ticketing.event.EventRepository;
import com.example.ticketing.event.EventService;
import com.example.ticketing.event.UpdateEventRequest;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Each test checks a rule that must hold no matter in which order the threads run. A race does not go wrong every time,
 * so the tests are repeated to find a missing lock reliably.
 */
@IntegrationTest
@Tag("concurrency")
class ReservationConcurrencyTest {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private ReservationProperties properties;

    @Autowired
    private EventService eventService;

    @Autowired
    private EventRepository events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    private TestUser organizer;
    private CurrentUser customer;

    @BeforeEach
    void createUsers() {
        organizer = testUsers.create(Role.ORGANIZER);
        customer = testUsers.create(Role.CUSTOMER).asCurrentUser();
    }

    @RepeatedTest(5)
    void fiftyCustomersCannotBuyMoreThanTenSeats() throws InterruptedException {
        Event event = testEvents.published(organizer, 10);

        List<Outcome<ReservationResponse>> outcomes = Concurrently.run(50, () -> reserve(event, 1));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(10);
        assertAllFailuresAre(ErrorCode.INSUFFICIENT_SEATS, outcomes);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(10);
    }

    @RepeatedTest(5)
    void groupsAreNeverSplit() throws InterruptedException {
        Event event = testEvents.published(organizer, 10);

        List<Outcome<ReservationResponse>> outcomes = Concurrently.run(20, () -> reserve(event, 3));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(3);
        assertAllFailuresAre(ErrorCode.INSUFFICIENT_SEATS, outcomes);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(9);
    }

    @RepeatedTest(5)
    void simultaneousRequestsOfOneCustomerDoNotExceedTheLimit() throws InterruptedException {
        Event event = testEvents.publishedWithLimit(organizer, 100, 4);

        List<Outcome<ReservationResponse>> outcomes = Concurrently.run(20, () -> reserve(event, 1));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(4);
        assertAllFailuresAre(ErrorCode.CUSTOMER_SEAT_LIMIT_EXCEEDED, outcomes);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(4);
    }

    @RepeatedTest(10)
    void reducingTheCapacityWhileSeatsAreSoldDoesNotOversell() throws InterruptedException {
        Event event = testEvents.published(organizer, 10);
        List<Callable<Object>> actions = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            actions.add(() -> reserve(event, 1));
        }
        actions.add(5, () -> reduceCapacity(event, 5));

        List<Outcome<Object>> outcomes = Concurrently.run(actions);

        int capacity = events.findById(event.getId()).orElseThrow().getCapacity();
        assertThat(reservations.occupiedSeats(event.getId())).isLessThanOrEqualTo(capacity);
        assertThat(capacity).isEqualTo(outcomes.get(5).succeeded() ? 5 : 10);
        assertThat(outcomes)
                .filteredOn(outcome -> !outcome.succeeded())
                .allSatisfy(outcome -> assertThat(outcome.failure()).isInstanceOf(ConflictException.class));
    }

    @RepeatedTest(20)
    void aSuccessfulCancellationIsNeverUndoneByAConfirmation() throws InterruptedException {
        UUID id = savePending(Duration.ZERO);

        List<Outcome<ReservationResponse>> outcomes = Concurrently.run(List.of(
                () -> reservationService.confirm(id, customer), () -> reservationService.cancel(id, customer)));

        assertThat(outcomes.get(1).succeeded()).isTrue();
        assertThat(statusOf(id)).isEqualTo(ReservationStatus.CANCELLED);
        assertAllFailuresAre(ErrorCode.INVALID_RESERVATION_STATE, outcomes);
    }

    /** Both happen at the end of the 15 minutes. With every repetition, a quarter of a millisecond more is left. */
    @RepeatedTest(20)
    void aReservationIsEitherConfirmedInTimeOrExpired(RepetitionInfo repetition) throws InterruptedException {
        Duration left = Duration.ofMillis(repetition.getCurrentRepetition()).dividedBy(4);
        UUID id = savePending(properties.pendingTtl().minus(left));

        List<Outcome<Object>> outcomes = Concurrently.run(List.of(
                () -> reservationService.confirm(id, customer), () -> reservationService.expireOverdueBatch()));
        reservationService.expireOverdueBatch();

        assertThat(outcomes.get(1).succeeded()).isTrue();
        assertThat(statusOf(id))
                .isEqualTo(outcomes.get(0).succeeded() ? ReservationStatus.CONFIRMED : ReservationStatus.CANCELLED);
        assertAllFailuresAre(ErrorCode.INVALID_RESERVATION_STATE, outcomes);
    }

    /** Waiting for the lock can take seconds, so the time must not be read before. */
    @Test
    void anEventThatStartsWhileAReservationWaitsForItsLockCannotBeReserved() throws InterruptedException {
        Event event = testEvents.startingIn(Duration.ofMillis(500), organizer, 10);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CountDownLatch locked = new CountDownLatch(1);

        List<Outcome<Object>> outcomes = Concurrently.run(List.of(
                () -> transaction.execute(status -> {
                    events.findByIdForUpdate(event.getId());
                    locked.countDown();
                    await().until(() -> event.hasStarted(Instant.now()));
                    return null;
                }),
                () -> {
                    locked.await();
                    return reserve(event, 1);
                }));

        assertThat(outcomes.get(0).succeeded()).isTrue();
        assertThat(outcomes.get(1).succeeded()).isFalse();
        assertAllFailuresAre(ErrorCode.EVENT_ALREADY_STARTED, outcomes);
    }

    /** With REPEATABLE_READ the seats would be counted as they were before the lock was granted. */
    @Test
    void refusesToRunInATransactionWithAnUnsafeIsolationLevel() {
        Event event = testEvents.published(organizer, 10);
        TransactionTemplate repeatableRead = new TransactionTemplate(transactionManager);
        repeatableRead.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);

        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> repeatableRead.execute(status -> reserve(event, 1)));
        assertThat(reservations.occupiedSeats(event.getId())).isZero();
    }

    private ReservationResponse reserve(Event event, int seats) {
        return reservationService.reserve(event.getId(), new CreateReservationRequest(seats), customer);
    }

    private Object reduceCapacity(Event event, int capacity) {
        UpdateEventRequest request = new UpdateEventRequest(
                event.getTitle(),
                event.getVenue(),
                event.getStartsAt(),
                event.getEndsAt(),
                capacity,
                null,
                event.getVersion());
        return eventService.update(event.getId(), request, organizer.asCurrentUser());
    }

    private UUID savePending(Duration age) {
        Event event = testEvents.published(organizer, 10);
        return reservations
                .save(new Reservation(event.getId(), customer.id(), 1, Instant.now().minus(age)))
                .getId();
    }

    private ReservationStatus statusOf(UUID id) {
        return reservations.findById(id).orElseThrow().getStatus();
    }

    private static <T> void assertAllFailuresAre(ErrorCode expected, List<Outcome<T>> outcomes) {
        assertThat(outcomes)
                .filteredOn(outcome -> !outcome.succeeded())
                .allSatisfy(outcome -> assertThat(outcome.failure())
                        .asInstanceOf(type(ConflictException.class))
                        .returns(expected, ConflictException::getCode));
    }
}
