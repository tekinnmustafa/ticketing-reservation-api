package com.example.ticketing.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditLog;
import com.example.ticketing.audit.AuditLogRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class EventApiTest {

    private static final Instant STARTS_AT =
            Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.SECONDS);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private EventRepository events;

    @Autowired
    private AuditLogRepository auditLogs;

    private TestUser organizer;
    private TestUser otherOrganizer;
    private TestUser customer;
    private TestUser admin;

    @BeforeEach
    void createUsers() {
        organizer = testUsers.create(Role.ORGANIZER);
        otherOrganizer = testUsers.create(Role.ORGANIZER);
        customer = testUsers.create(Role.CUSTOMER);
        admin = testUsers.create(Role.ADMIN);
    }

    @Test
    void createsADraftOwnedByTheCaller() throws Exception {
        ResultActions response = send(post("/api/events"), organizer, body("Concert", 100, null));

        String id = read(response, "$.id");
        response.andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/events/" + id)))
                .andExpect(jsonPath("$.ownerId").value(organizer.id().toString()))
                .andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.version").value(0));
        assertThat(auditActionsOf(id)).containsExactly(AuditAction.EVENT_CREATED);
    }

    @Test
    void followsTheWholeLifecycle() throws Exception {
        String id = createEvent(organizer, "Concert");

        send(put("/api/events/" + id), organizer, body("Renamed", 50, 0L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed"))
                .andExpect(jsonPath("$.capacity").value(50))
                .andExpect(jsonPath("$.version").value(1));
        send(post("/api/events/" + id + "/publish"), organizer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true))
                .andExpect(jsonPath("$.version").value(2));
        send(post("/api/events/" + id + "/publish"), organizer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_ALREADY_PUBLISHED"));
        send(delete("/api/events/" + id), organizer)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_ALREADY_PUBLISHED"));

        assertThat(auditActionsOf(id))
                .containsExactlyInAnyOrder(
                        AuditAction.EVENT_CREATED, AuditAction.EVENT_UPDATED, AuditAction.EVENT_PUBLISHED);
    }

    @Test
    void theLimitPerCustomerIsOptional() throws Exception {
        String id = createEvent(organizer, "Concert");
        send(get("/api/events/" + id), organizer).andExpect(jsonPath("$.maxSeatsPerCustomer").doesNotExist());

        send(put("/api/events/" + id), organizer, withLimit(4, body("Concert", 100, 0L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxSeatsPerCustomer").value(4));
        // PUT replaces the whole event
        send(put("/api/events/" + id), organizer, body("Concert", 100, 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxSeatsPerCustomer").doesNotExist());

    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    void theLimitPerCustomerLiesBetweenOneAndTheCapacity(int limit) throws Exception {
        send(post("/api/events"), organizer, withLimit(limit, body("Concert", 100, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("maxSeatsPerCustomer"));
    }

    @Test
    void theCapacityCannotDropBelowTheLimitPerCustomer() throws Exception {
        String created = content(send(post("/api/events"), organizer, withLimit(100, body("Concert", 100, null)))
                .andExpect(status().isCreated()));
        String id = JsonPath.read(created, "$.id");

        send(put("/api/events/" + id), organizer, withLimit(100, body("Concert", 99, 0L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("maxSeatsPerCustomer"));
        send(put("/api/events/" + id), organizer, withLimit(99, body("Concert", 99, 0L)))
                .andExpect(status().isOk());
    }

    @Test
    void customersSeeTheLimitBeforeTheyReserve() throws Exception {
        String title = "Limited " + UUID.randomUUID();
        String event = withLimit(4, body(title, 100, null));
        String id = read(send(post("/api/events"), organizer, event).andExpect(status().isCreated()), "$.id");
        send(post("/api/events/" + id + "/publish"), organizer).andExpect(status().isOk());

        send(get("/api/events/public").param("q", title), null)
                .andExpect(jsonPath("$.items[0].maxSeatsPerCustomer").value(4));
    }

    @Test
    void deletesADraft() throws Exception {
        String id = createEvent(organizer, "Concert");

        send(delete("/api/events/" + id), organizer).andExpect(status().isNoContent());

        send(get("/api/events/" + id), organizer).andExpect(status().isNotFound());
        assertThat(auditActionsOf(id)).contains(AuditAction.EVENT_DELETED);
    }

    @Test
    void rejectsAnUpdateBasedOnAnOutdatedVersion() throws Exception {
        String id = createEvent(organizer, "Concert");
        send(put("/api/events/" + id), organizer, body("First", 100, 0L)).andExpect(status().isOk());

        send(put("/api/events/" + id), organizer, body("Second", 100, 0L))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

        send(get("/api/events/" + id), organizer).andExpect(jsonPath("$.title").value("First"));
    }

    @Test
    void reportsInvalidValues() throws Exception {
        send(post("/api/events"), organizer, """
                {"title": "", "venue": "Hall", "startsAt": "%s", "endsAt": "%s", "capacity": 0}"""
                        .formatted(STARTS_AT, STARTS_AT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'endsAt')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'capacity')]").exists());
    }

    @Test
    void namesEveryMissingField() throws Exception {
        send(post("/api/events"), organizer, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field")
                        .value(containsInAnyOrder("title", "venue", "startsAt", "endsAt", "capacity")));
    }

    /** H2 would store both, but PostgreSQL cannot. */
    @Test
    void rejectsValuesThatNotEveryDatabaseCanStore() throws Exception {
        send(post("/api/events"), organizer, """
                {"title": "a\\u0000b", "venue": "a\\u0000b", "capacity": 10,
                 "startsAt": "+10000-01-01T18:00:00Z", "endsAt": "+10000-01-01T20:00:00Z"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field")
                        .value(containsInAnyOrder("title", "venue", "startsAt", "endsAt")));
    }

    @Test
    void rejectsAFractionAsCapacityInsteadOfRoundingIt() throws Exception {
        send(post("/api/events"), organizer, body("Jazz", 987, null).replace("987", "987.9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void rejectsEventsInThePast() throws Exception {
        send(post("/api/events"), organizer, """
                {"title": "Old", "venue": "Hall", "startsAt": "2020-01-01T10:00:00Z",
                 "endsAt": "2020-01-01T12:00:00Z", "capacity": 10}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("startsAt"));
    }

    @ParameterizedTest(name = "{1} {2} as {0} -> {3}")
    @CsvSource({
        "OWNER,     GET,    '',       200",
        "OWNER,     PUT,    '',       200",
        "OWNER,     POST,   /publish, 200",
        "OWNER,     DELETE, '',       204",
        "ADMIN,     GET,    '',       200",
        "ADMIN,     PUT,    '',       200",
        "ADMIN,     POST,   /publish, 200",
        "ADMIN,     DELETE, '',       204",
        "ORGANIZER, GET,    '',       403",
        "ORGANIZER, PUT,    '',       403",
        "ORGANIZER, POST,   /publish, 403",
        "ORGANIZER, DELETE, '',       403",
        "CUSTOMER,  GET,    '',       403",
        "CUSTOMER,  PUT,    '',       403",
        "CUSTOMER,  POST,   /publish, 403",
        "CUSTOMER,  DELETE, '',       403",
        "ANONYMOUS, GET,    '',       401",
        "ANONYMOUS, PUT,    '',       401",
        "ANONYMOUS, POST,   /publish, 401",
        "ANONYMOUS, DELETE, '',       401",
    })
    void onlyTheOwnerAndAdminsCanManageADraft(String caller, String method, String action, int expectedStatus)
            throws Exception {
        String id = createEvent(organizer, "Concert");
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), "/api/events/" + id + action);

        send(request, callerNamed(caller), body("Changed", 10, 0L)).andExpect(status().is(expectedStatus));

        if (expectedStatus >= 400) {
            assertThat(events.findById(UUID.fromString(id))).hasValueSatisfying(event -> {
                assertThat(event.getTitle()).isEqualTo("Concert");
                assertThat(event.isPublished()).isFalse();
            });
        }
    }

    @Test
    void customersCannotCreateEvents() throws Exception {
        send(post("/api/events"), customer, body("Concert", 100, null)).andExpect(status().isForbidden());
    }

    @Test
    void everyUserCanReadAPublishedEvent() throws Exception {
        String id = createEvent(organizer, "Concert");
        send(post("/api/events/" + id + "/publish"), organizer);

        send(get("/api/events/" + id), customer).andExpect(status().isOk());
    }

    @Test
    void organizersListOnlyTheirOwnEvents() throws Exception {
        String own = createEvent(organizer, "Own");
        createEvent(otherOrganizer, "Foreign");

        send(get("/api/events"), organizer)
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].id").value(own));
        send(get("/api/events").param("ownerId", organizer.id().toString()), organizer)
                .andExpect(jsonPath("$.totalItems").value(1));
        send(get("/api/events").param("ownerId", otherOrganizer.id().toString()), organizer)
                .andExpect(status().isForbidden());
    }

    @Test
    void adminsCanListTheEventsOfAnyOwner() throws Exception {
        createEvent(organizer, "First");
        createEvent(organizer, "Second");
        createEvent(otherOrganizer, "Foreign");

        send(get("/api/events").param("ownerId", organizer.id().toString()), admin)
                .andExpect(jsonPath("$.totalItems").value(2));
    }

    @Test
    void customersCannotListDrafts() throws Exception {
        send(get("/api/events"), customer).andExpect(status().isForbidden());
    }

    @Test
    void splitsListsIntoPages() throws Exception {
        for (int i = 0; i < 3; i++) {
            createEvent(organizer, "Same start " + i);
        }

        List<String> firstPage = JsonPath.read(
                content(send(get("/api/events").param("size", "2"), organizer)
                        .andExpect(jsonPath("$.totalItems").value(3))
                        .andExpect(jsonPath("$.totalPages").value(2))),
                "$.items[*].id");
        List<String> secondPage = JsonPath.read(
                content(send(get("/api/events").param("size", "2").param("page", "1"), organizer)), "$.items[*].id");

        assertThat(firstPage).hasSize(2);
        assertThat(secondPage).hasSize(1).doesNotContainAnyElementsOf(firstPage);
    }

    @ParameterizedTest
    @CsvSource({"size,0", "size,101", "size,abc", "page,-1", "page,2147483647"})
    void rejectsInvalidPaging(String parameter, String value) throws Exception {
        send(get("/api/events").param(parameter, value), organizer)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(parameter));
    }

    @Test
    void rejectsAMalformedId() throws Exception {
        send(get("/api/events/not-a-uuid"), organizer).andExpect(status().isBadRequest());
    }

    private String createEvent(TestUser owner, String title) throws Exception {
        return read(send(post("/api/events"), owner, body(title, 100, null)).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user) throws Exception {
        return send(request, user, "");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user, String json) throws Exception {
        if (user != null) {
            request.header(AUTHORIZATION, user.bearerToken());
        }
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private TestUser callerNamed(String name) {
        return switch (name) {
            case "OWNER" -> organizer;
            case "ORGANIZER" -> otherOrganizer;
            case "CUSTOMER" -> customer;
            case "ADMIN" -> admin;
            default -> null;
        };
    }

    private List<AuditAction> auditActionsOf(String eventId) {
        return auditLogs.findAll().stream()
                .filter(entry -> UUID.fromString(eventId).equals(entry.getResourceId()))
                .map(AuditLog::getAction)
                .toList();
    }

    private static String body(String title, int capacity, Long version) {
        return """
                {"title": "%s", "venue": "Main Hall", "startsAt": "%s", "endsAt": "%s",
                 "capacity": %d, "version": %d}"""
                .formatted(title, STARTS_AT, STARTS_AT.plus(Duration.ofHours(2)), capacity, version);
    }

    private static String withLimit(int maxSeatsPerCustomer, String body) {
        return body.replace("}", ", \"maxSeatsPerCustomer\": %d}".formatted(maxSeatsPerCustomer));
    }

    private static String read(ResultActions response, String path) throws Exception {
        return JsonPath.read(content(response), path);
    }

    private static String content(ResultActions response) throws Exception {
        return response.andReturn().getResponse().getContentAsString();
    }
}
