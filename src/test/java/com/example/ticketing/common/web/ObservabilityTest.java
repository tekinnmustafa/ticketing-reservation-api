package com.example.ticketing.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.event.Event;
import com.example.ticketing.reservation.CreateReservationRequest;
import com.example.ticketing.reservation.ReservationService;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityTest {

    private static final String REQUEST_ID = "X-Request-Id";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    private TestUser customer;
    private Event event;

    @BeforeEach
    void createEvent() {
        customer = testUsers.create(Role.CUSTOMER);
        event = testEvents.published(testUsers.create(Role.ORGANIZER), 2);
    }

    @Test
    void everyResponseHasARequestIdEvenIfSecurityRejectsTheRequest() throws Exception {
        mvc.perform(get("/api/events/public"))
                .andExpect(status().isOk())
                .andExpect(header().string(REQUEST_ID, matchesPattern("[0-9a-f-]{36}")));
        mvc.perform(get("/api/events"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(REQUEST_ID, matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void logLinesOfARequestCarryItsIdButNotItsQuery(CapturedOutput output) throws Exception {
        String id = "client-" + UUID.randomUUID();

        mvc.perform(get("/api/events/public").param("q", "private-term").header(REQUEST_ID, id))
                .andExpect(header().string(REQUEST_ID, id));

        assertThat(output)
                .containsPattern("\\[" + id + "].*GET /api/events/public -> 200 in \\d+ ms")
                .doesNotContain("private-term");
    }

    /** The database names the values that violate a unique constraint, and Hibernate would log them. */
    @Test
    void simultaneousDuplicatesDoNotPutPersonalDataIntoTheLog(CapturedOutput output) throws Exception {
        String key = "key-" + UUID.randomUUID();
        String email = UUID.randomUUID() + "@example.com";

        Concurrently.run(10, () -> reserve(key));
        Concurrently.run(10, () -> mvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"password\": \"long-enough\"}".formatted(email))));

        assertThat(output).contains("POST /api/auth/register -> 409").doesNotContain(key, email);
    }

    @ParameterizedTest
    @ValueSource(strings = {"forged\nlog line", "with space", "<script>", ""})
    void replacesUnsafeRequestIds(String unsafe) throws Exception {
        mvc.perform(get("/api/events/public").header(REQUEST_ID, unsafe))
                .andExpect(header().string(REQUEST_ID, matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void replacesOverlongRequestIds() throws Exception {
        mvc.perform(get("/api/events/public").header(REQUEST_ID, "a".repeat(65)))
                .andExpect(header().string(REQUEST_ID, matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void healthIsPublicButMetricsAreForAdmins() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());

        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        getMetrics(testUsers.create(Role.CUSTOMER)).andExpect(status().isForbidden());
        getMetrics(testUsers.create(Role.ORGANIZER)).andExpect(status().isForbidden());

        reserve(UUID.randomUUID().toString()).andExpect(status().isCreated());
        getMetrics(testUsers.create(Role.ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.names").value(hasItem("ticketing.reservations")));
    }

    @Test
    void countsReservationsAndReasonsOfFailure() throws Exception {
        double created = count("ticketing.reservations", "action", "CREATED");
        double soldOut = count("ticketing.errors", "code", "INSUFFICIENT_SEATS");
        String key = UUID.randomUUID().toString();

        reserve(key).andExpect(status().isCreated());
        reserve(key).andExpect(status().isCreated()); // Only a replay, not a second reservation
        reserve(UUID.randomUUID().toString()).andExpect(status().isCreated());
        reserve(UUID.randomUUID().toString()).andExpect(status().isConflict());

        assertThat(count("ticketing.reservations", "action", "CREATED")).isEqualTo(created + 2);
        assertThat(count("ticketing.errors", "code", "INSUFFICIENT_SEATS")).isEqualTo(soldOut + 1);
    }

    @Test
    void doesNotCountReservationsThatWereRolledBack() {
        double before = count("ticketing.reservations", "action", "CREATED");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        transaction.executeWithoutResult(status -> {
            reservationService.reserve(event.getId(), new CreateReservationRequest(1), customer.asCurrentUser());
            status.setRollbackOnly();
        });

        assertThat(count("ticketing.reservations", "action", "CREATED")).isEqualTo(before);
    }

    private double count(String metric, String tag, String value) {
        Counter counter = meters.find(metric).tag(tag, value).counter();
        return counter == null ? 0 : counter.count();
    }

    private ResultActions getMetrics(TestUser user) throws Exception {
        return mvc.perform(get("/actuator/metrics").header(AUTHORIZATION, user.bearerToken()));
    }

    private ResultActions reserve(String key) throws Exception {
        return mvc.perform(post("/api/events/" + event.getId() + "/reservations")
                .header(AUTHORIZATION, customer.bearerToken())
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seats\": 1}"));
    }
}
