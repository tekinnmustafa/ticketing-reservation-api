package com.example.ticketing.reservation;

import static com.example.ticketing.support.ReservationRequests.IDEMPOTENCY_KEY;
import static com.example.ticketing.support.ReservationRequests.reservationRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditLog;
import com.example.ticketing.audit.AuditLogRepository;
import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.event.Event;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class ReservationApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private ReservationExpiryJob expiryJob;

    @Autowired
    private AuditLogRepository auditLogs;

    private TestUser organizer;
    private TestUser customer;
    private Event event;

    @BeforeEach
    void createEvent() {
        organizer = testUsers.create(Role.ORGANIZER);
        customer = testUsers.create(Role.CUSTOMER);
        event = testEvents.published(organizer, 10);
    }

    @Test
    void createsAPendingReservation() throws Exception {
        ResultActions response = reserve(event, 3, customer);

        response.andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.seats").value(3))
                .andExpect(jsonPath("$.eventId").value(event.getId().toString()))
                .andExpect(jsonPath("$.userId").value(customer.id().toString()));
        assertThat(auditLogs.findAll())
                .filteredOn(entry -> customer.id().equals(entry.getActorId()))
                .singleElement()
                .returns(AuditAction.RESERVATION_CREATED, AuditLog::getAction)
                .returns(AuditResourceType.RESERVATION, AuditLog::getResourceType)
                .returns(idOf(response), AuditLog::getResourceId);
    }

    @Test
    void pendingReservationsAlreadyOccupyTheirSeats() throws Exception {
        reserve(event, 8, customer).andExpect(status().isCreated());

        reserve(event, 3, customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_SEATS"));
        reserve(event, 2, customer).andExpect(status().isCreated());
    }

    @Test
    void cancelledSeatsCanBeReservedAgain() throws Exception {
        UUID id = idOf(reserve(event, 10, customer));
        change(id, "cancel", customer).andExpect(status().isOk());

        reserve(event, 10, customer).andExpect(status().isCreated());
    }

    @Test
    void theLimitCountsAllSeatsOfOneCustomer() throws Exception {
        Event limited = testEvents.publishedWithLimit(organizer, 10, 4);
        UUID confirmed = idOf(reserve(limited, 3, customer));
        change(confirmed, "confirm", customer).andExpect(status().isOk());

        reserve(limited, 2, customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CUSTOMER_SEAT_LIMIT_EXCEEDED"));
        reserve(limited, 1, customer).andExpect(status().isCreated());
        reserve(limited, 1, customer).andExpect(status().isConflict());

        // Neither other customers nor other events are affected, and cancelled seats do not count
        reserve(limited, 4, testUsers.create(Role.CUSTOMER)).andExpect(status().isCreated());
        reserve(event, 5, customer).andExpect(status().isCreated());
        change(confirmed, "cancel", customer).andExpect(status().isOk());
        reserve(limited, 2, customer).andExpect(status().isCreated());
    }

    @Test
    void loweringTheLimitOnlyAffectsNewReservations() throws Exception {
        reserve(event, 3, customer).andExpect(status().isCreated());

        updateEvent(10, 2).andExpect(status().isOk());

        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(3);
        reserve(event, 1, customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CUSTOMER_SEAT_LIMIT_EXCEEDED"));
    }

    @Test
    void confirmingAndCancellingCanBeRepeatedSafely() throws Exception {
        UUID id = idOf(reserve(event, 1, customer));

        for (int i = 0; i < 2; i++) {
            change(id, "confirm", customer)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));
        }
        for (int i = 0; i < 2; i++) {
            change(id, "cancel", customer)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        }
        change(id, "confirm", customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_RESERVATION_STATE"));

        // Repetitions change nothing, so they are not audited
        assertThat(auditActionsOf(id))
                .containsExactlyInAnyOrder(
                        AuditAction.RESERVATION_CREATED,
                        AuditAction.RESERVATION_CONFIRMED,
                        AuditAction.RESERVATION_CANCELLED);
    }

    @Test
    void onlyPublishedFutureEventsCanBeReserved() throws Exception {
        reserve(testEvents.draft(organizer, 10), 1, customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_PUBLISHED"));
        reserve(testEvents.alreadyStarted(organizer, 10), 1, customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_ALREADY_STARTED"));
        reserve(UUID.randomUUID(), "{\"seats\": 1}", customer).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"seats\": 0}", "{\"seats\": -5}", "{}"})
    void rejectsInvalidSeatNumbers(String json) throws Exception {
        reserve(event.getId(), json, customer)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("seats"));
    }

    @Test
    void rejectsFractionsInsteadOfRoundingThem() throws Exception {
        reserve(event.getId(), "{\"seats\": 1.7}", customer)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(reservations.occupiedSeats(event.getId())).isZero();
    }

    @Test
    void customersFindTheirOwnReservationsNewestFirst() throws Exception {
        UUID first = idOf(reserve(event, 1, customer));
        UUID second = idOf(reserve(event, 2, customer));
        reserve(event, 3, testUsers.create(Role.CUSTOMER)).andExpect(status().isCreated());
        change(first, "cancel", customer).andExpect(status().isOk());

        read("/api/reservations", customer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].id").value(second.toString()))
                .andExpect(jsonPath("$.items[0].seats").value(2))
                .andExpect(jsonPath("$.items[1].id").value(first.toString()))
                .andExpect(jsonPath("$.items[1].status").value("CANCELLED"));
        read("/api/reservations?size=1&page=1", customer)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(first.toString()));
        read("/api/reservations?size=101", customer).andExpect(status().isBadRequest());
    }

    @Test
    void aReservationIsReadByItsOwnerAndAdminsOnly() throws Exception {
        UUID id = idOf(reserve(event, 2, customer));
        String path = "/api/reservations/" + id;

        for (TestUser reader : List.of(customer, testUsers.create(Role.ADMIN))) {
            read(path, reader)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.userId").value(customer.id().toString()))
                    .andExpect(jsonPath("$.status").value("PENDING"));
        }
        read(path, testUsers.create(Role.CUSTOMER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.seats").doesNotExist());
        read("/api/reservations/" + UUID.randomUUID(), customer).andExpect(status().isNotFound());
    }

    @Test
    void adminsListTheReservationsOfEverybody() throws Exception {
        UUID id = idOf(reserve(event, 1, customer));

        read("/api/reservations?size=1", testUsers.create(Role.ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()));
    }

    @Test
    void customersCannotTouchReservationsOfOthers() throws Exception {
        UUID id = idOf(reserve(event, 1, customer));
        TestUser stranger = testUsers.create(Role.CUSTOMER);

        change(id, "confirm", stranger).andExpect(status().isForbidden());
        change(id, "cancel", stranger).andExpect(status().isForbidden());

        assertThat(statusOf(id)).isEqualTo(ReservationStatus.PENDING);
    }

    @Test
    void adminsCanManageEveryReservation() throws Exception {
        UUID id = idOf(reserve(event, 1, customer));
        TestUser admin = testUsers.create(Role.ADMIN);

        change(id, "confirm", admin).andExpect(status().isOk());
        reserve(event, 1, admin).andExpect(status().isCreated());
    }

    @Test
    void organizersCannotUseReservations() throws Exception {
        UUID id = idOf(reserve(event, 1, customer));

        reserve(event, 1, organizer).andExpect(status().isForbidden());
        read("/api/reservations/" + id, organizer).andExpect(status().isForbidden());
        change(id, "confirm", organizer).andExpect(status().isForbidden());
        change(id, "cancel", organizer).andExpect(status().isForbidden());
    }

    @Test
    void reservationsRequireAToken() throws Exception {
        mvc.perform(post("/api/events/" + event.getId() + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seats\": 1}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void capacityCannotDropBelowTheOccupiedSeats() throws Exception {
        reserve(event, 6, customer).andExpect(status().isCreated());

        updateCapacity(5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAPACITY_BELOW_OCCUPIED_SEATS"));
        updateCapacity(6).andExpect(status().isOk());
        reserve(event, 1, customer).andExpect(status().isConflict());
    }

    @Test
    void overdueReservationsReleaseTheirSeats() {
        UUID overdue = saveReservation(Duration.ofMinutes(16), false);
        UUID recent = saveReservation(Duration.ofMinutes(14), false);
        UUID confirmed = saveReservation(Duration.ofDays(1), true);

        expiryJob.expireOverdueReservations();

        assertThat(statusOf(overdue)).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(statusOf(recent)).isEqualTo(ReservationStatus.PENDING);
        assertThat(statusOf(confirmed)).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(2);
        assertThat(auditActionsOf(overdue)).containsExactly(AuditAction.RESERVATION_EXPIRED);
    }

    @Test
    void overdueReservationsCannotBeConfirmedEvenIfTheJobHasNotRunYet() throws Exception {
        UUID overdue = saveReservation(Duration.ofMinutes(16), false);
        UUID recent = saveReservation(Duration.ofMinutes(14), false);

        change(overdue, "confirm", customer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_RESERVATION_STATE"));
        change(recent, "confirm", customer).andExpect(status().isOk());

        // Only the job releases the seats, so that they are never sold while somebody is still confirming
        assertThat(statusOf(overdue)).isEqualTo(ReservationStatus.PENDING);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(2);
    }

    @Test
    void expiresMoreReservationsThanFitIntoOneBatch() {
        for (int i = 0; i < 101; i++) {
            saveReservation(Duration.ofHours(1), false);
        }

        expiryJob.expireOverdueReservations();

        assertThat(reservations.occupiedSeats(event.getId())).isZero();
    }

    private ResultActions reserve(Event target, int seats, TestUser user) throws Exception {
        return mvc.perform(reservationRequest(target, seats, user).header(IDEMPOTENCY_KEY, UUID.randomUUID()));
    }

    private ResultActions reserve(UUID eventId, String json, TestUser user) throws Exception {
        return mvc.perform(reservationRequest(eventId, json, user).header(IDEMPOTENCY_KEY, UUID.randomUUID()));
    }

    private ResultActions read(String path, TestUser user) throws Exception {
        return mvc.perform(get(path).header(AUTHORIZATION, user.bearerToken()));
    }

    private ResultActions change(UUID reservationId, String action, TestUser user) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/" + action)
                .header(AUTHORIZATION, user.bearerToken()));
    }

    private ResultActions updateCapacity(int capacity) throws Exception {
        return updateEvent(capacity, null);
    }

    private ResultActions updateEvent(int capacity, Integer maxSeatsPerCustomer) throws Exception {
        return mvc.perform(put("/api/events/" + event.getId())
                .header(AUTHORIZATION, organizer.bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "Concert", "venue": "Hall", "startsAt": "%s", "endsAt": "%s",
                         "capacity": %d, "maxSeatsPerCustomer": %d, "version": %d}"""
                        .formatted(
                                event.getStartsAt(),
                                event.getEndsAt(),
                                capacity,
                                maxSeatsPerCustomer,
                                event.getVersion())));
    }

    private UUID saveReservation(Duration age, boolean confirmed) {
        Reservation reservation =
                new Reservation(event.getId(), customer.id(), 1, Instant.now().minus(age));
        if (confirmed) {
            reservation.confirm(reservation.getCreatedAt(), Duration.ofMinutes(15));
        }
        return reservations.save(reservation).getId();
    }

    private static UUID idOf(ResultActions response) throws Exception {
        String json = response.andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    private ReservationStatus statusOf(UUID id) {
        return reservations.findById(id).orElseThrow().getStatus();
    }

    private List<AuditAction> auditActionsOf(UUID id) {
        return auditLogs.findAll().stream()
                .filter(entry -> id.equals(entry.getResourceId()))
                .map(AuditLog::getAction)
                .toList();
    }
}
