package com.example.ticketing.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.ticketing.audit.AuditLogRepository;
import com.example.ticketing.event.Event;
import com.example.ticketing.reservation.Reservation;
import com.example.ticketing.reservation.ReservationRepository;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Goes through HTTP on purpose: what counts is what a client gets when it repeats a request. */
@IntegrationTest
class IdempotentReservationTest {

    private static final String REPLAYED = "Idempotent-Replayed";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private IdempotencyKeyRepository keys;

    @Autowired
    private AuditLogRepository auditLogs;

    @Autowired
    private IdempotencyExecutor executor;

    private TestUser organizer;
    private TestUser customer;
    private Event event;
    private String key;

    @BeforeEach
    void createEvent() {
        organizer = testUsers.create(Role.ORGANIZER);
        customer = testUsers.create(Role.CUSTOMER);
        event = testEvents.published(organizer, 10);
        key = UUID.randomUUID().toString();
    }

    @Test
    void aRepeatedRequestGetsTheFirstResponseAndReservesOnlyOnce() throws Exception {
        MockHttpServletResponse first = reserve(event, 3, key, customer);
        MockHttpServletResponse second = reserve(event, 3, key, customer);

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(first.getHeader(REPLAYED)).isEqualTo("false");
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(3);
    }

    @Test
    void aRepetitionReturnsTheOriginalResponseEvenIfTheReservationHasChanged() throws Exception {
        String first = reserve(event, 1, key, customer).getContentAsString();
        mvc.perform(post("/api/reservations/" + JsonPath.read(first, "$.id") + "/confirm")
                .header(AUTHORIZATION, customer.bearerToken()));

        assertThat(reserve(event, 1, key, customer).getContentAsString()).isEqualTo(first);
    }

    @Test
    void differentKeysAreDifferentReservations() throws Exception {
        reserve(event, 1, key, customer);
        reserve(event, 1, UUID.randomUUID().toString(), customer);

        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(2);
    }

    @Test
    void aKeyCannotBeReusedForAnotherRequest() throws Exception {
        reserve(event, 1, key, customer);

        assertError(422, "IDEMPOTENCY_KEY_REUSED", reserve(event, 2, key, customer));
        assertError(422, "IDEMPOTENCY_KEY_REUSED", reserve(testEvents.published(organizer, 10), 1, key, customer));
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(1);
    }

    @Test
    void keysOfDifferentUsersAreIndependent() throws Exception {
        String first = reserve(event, 1, key, customer).getContentAsString();
        MockHttpServletResponse other = reserve(event, 1, key, testUsers.create(Role.CUSTOMER));

        assertThat(other.getStatus()).isEqualTo(201);
        assertThat(other.getHeader(REPLAYED)).isEqualTo("false");
        assertThat(other.getContentAsString()).isNotEqualTo(first);
    }

    @Test
    void aFailedRequestCanBeRetriedWithTheSameKey() throws Exception {
        String soldOut = reserve(event, 10, UUID.randomUUID().toString(), customer).getContentAsString();
        assertError(409, "INSUFFICIENT_SEATS", reserve(event, 1, key, customer));

        mvc.perform(post("/api/reservations/" + JsonPath.read(soldOut, "$.id") + "/cancel")
                .header(AUTHORIZATION, customer.bearerToken()));

        assertThat(reserve(event, 1, key, customer).getStatus()).isEqualTo(201);
    }

    @Test
    void theKeyIsRequired() throws Exception {
        MockHttpServletResponse response =
                mvc.perform(request(event, 1, customer)).andReturn().getResponse();

        assertError(400, "INVALID_REQUEST", response);
        assertThat(response.getContentAsString()).contains("Idempotency-Key");
        assertThat(reservations.occupiedSeats(event.getId())).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 256})
    void rejectsKeysOfInvalidLength(int length) throws Exception {
        MockHttpServletResponse response = reserve(event, 1, "k".repeat(length), customer);

        assertError(400, "VALIDATION_FAILED", response);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.errors[0].field"))
                .isEqualTo("Idempotency-Key");
    }

    @Test
    void anExpiredKeyStartsANewReservation() throws Exception {
        saveExpiredKey();

        MockHttpServletResponse response = reserve(event, 1, key, customer);

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getHeader(REPLAYED)).isEqualTo("false");
        assertThat(reserve(event, 1, key, customer).getHeader(REPLAYED)).isEqualTo("true");
    }

    /** Only a duplicate key may be answered with an earlier response or a request to try again. */
    @Test
    void otherDatabaseErrorsAreNotMistakenForADuplicate() {
        IdempotentRequest unknownUser = new IdempotentRequest(UUID.randomUUID(), key, "POST /test", "payload");

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> executor.execute(unknownUser, 201, String.class, () -> "done"));
    }

    @RepeatedTest(5)
    void simultaneousRepetitionsReserveOnlyOnce() throws Exception {
        assertSimultaneousRepetitionsReserveOnlyOnce();
    }

    @RepeatedTest(5)
    void simultaneousRepetitionsReserveOnlyOnceWithAnExpiredKey() throws Exception {
        saveExpiredKey();

        assertSimultaneousRepetitionsReserveOnlyOnce();
    }

    @RepeatedTest(5)
    void ofSimultaneousDifferentRequestsWithTheSameKeyOnlyOneWins() throws Exception {
        List<Callable<MockHttpServletResponse>> requests = new ArrayList<>();
        for (int seats = 1; seats <= 5; seats++) {
            int requested = seats;
            requests.add(() -> reserve(event, requested, key, customer));
        }

        List<Integer> statuses = statusesOf(Concurrently.run(requests));

        assertThat(statuses).containsExactlyInAnyOrder(201, 422, 422, 422, 422);
        assertThat(reservationsOfEvent()).hasSize(1);
    }

    /** Far more requests than database connections: none of them may need a second connection while holding one. */
    @RepeatedTest(5)
    void manyDifferentKeysNeitherOversellNorExhaustTheConnections() throws Exception {
        List<Integer> statuses = statusesOf(Concurrently.run(
                50, () -> reserve(event, 1, UUID.randomUUID().toString(), customer)));

        assertThat(statuses).filteredOn(status -> status == 201).hasSize(10);
        assertThat(statuses).filteredOn(status -> status == 409).hasSize(40);
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(10);
    }

    private void assertSimultaneousRepetitionsReserveOnlyOnce() throws Exception {
        List<Outcome<MockHttpServletResponse>> outcomes =
                Concurrently.run(20, () -> reserve(event, 1, key, customer));

        assertThat(statusesOf(outcomes)).containsOnly(201);
        assertThat(outcomes)
                .extracting(outcome -> outcome.result().getContentAsString())
                .containsOnly(outcomes.get(0).result().getContentAsString());
        assertThat(outcomes)
                .filteredOn(outcome -> "false".equals(outcome.result().getHeader(REPLAYED)))
                .hasSize(1);
        assertThat(reservationsOfEvent()).hasSize(1);
        assertThat(auditLogs.findAll())
                .filteredOn(entry -> customer.id().equals(entry.getActorId()))
                .hasSize(1);
    }

    private MockHttpServletResponse reserve(Event target, int seats, String idempotencyKey, TestUser user)
            throws Exception {
        return mvc.perform(request(target, seats, user).header("Idempotency-Key", idempotencyKey))
                .andReturn()
                .getResponse();
    }

    private static MockHttpServletRequestBuilder request(Event target, int seats, TestUser user) {
        return post("/api/events/" + target.getId() + "/reservations")
                .header(AUTHORIZATION, user.bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seats\": %d}".formatted(seats));
    }

    private void saveExpiredKey() {
        IdempotencyKey expired = new IdempotencyKey(
                customer.id(),
                key,
                "POST /api/events/{eventId}/reservations",
                "0".repeat(64),
                Instant.now().minus(Duration.ofHours(25)),
                Duration.ofHours(24));
        expired.complete(201, "{}", "0".repeat(64));
        keys.save(expired);
    }

    private List<Reservation> reservationsOfEvent() {
        return reservations.findAll().stream()
                .filter(reservation -> reservation.getEventId().equals(event.getId()))
                .toList();
    }

    private static List<Integer> statusesOf(List<Outcome<MockHttpServletResponse>> outcomes) {
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.failure()).isNull());
        return outcomes.stream().map(outcome -> outcome.result().getStatus()).toList();
    }

    private static void assertError(int status, String code, MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code")).isEqualTo(code);
    }
}
