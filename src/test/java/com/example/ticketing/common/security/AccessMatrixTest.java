package com.example.ticketing.common.security;

import static com.example.ticketing.common.security.AccessMatrixTest.Caller.ADMIN;
import static com.example.ticketing.common.security.AccessMatrixTest.Caller.ANONYMOUS;
import static com.example.ticketing.common.security.AccessMatrixTest.Caller.CUSTOMER;
import static com.example.ticketing.common.security.AccessMatrixTest.Caller.ORGANIZER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.ticketing.TicketingApplication;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.user.Role;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Checks for every endpoint which role gets in. The ids in the paths do not exist, so whoever gets in usually sees a
 * 404; rules about the owner of a resource are tested together with the feature itself.
 */
@IntegrationTest
class AccessMatrixTest {

    enum Caller {
        ANONYMOUS,
        CUSTOMER,
        ORGANIZER,
        ADMIN
    }

    private static final String EVENT = """
            {"title": "Concert", "venue": "Hall", "startsAt": "2030-05-01T18:00:00Z", "endsAt": "2030-05-01T20:00:00Z",
             "capacity": 10, "version": 0}""";

    private static final List<Endpoint> API = List.of(
            allow(POST, "/api/auth/register", "{}", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(POST, "/api/auth/login", "{}", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(POST, "/api/auth/refresh", "{}", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(POST, "/api/auth/logout", "{}", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/api/events/public", "", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/api/events/{id}", "", CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/api/events", "", ORGANIZER, ADMIN),
            allow(POST, "/api/events", EVENT, ORGANIZER, ADMIN),
            allow(PUT, "/api/events/{id}", EVENT, ORGANIZER, ADMIN),
            allow(DELETE, "/api/events/{id}", "", ORGANIZER, ADMIN),
            allow(POST, "/api/events/{id}/publish", "", ORGANIZER, ADMIN),
            allow(POST, "/api/events/{eventId}/reservations", "{\"seats\": 1}", CUSTOMER, ADMIN),
            allow(GET, "/api/reservations", "", CUSTOMER, ADMIN),
            allow(GET, "/api/reservations/{id}", "", CUSTOMER, ADMIN),
            allow(POST, "/api/reservations/{id}/confirm", "", CUSTOMER, ADMIN),
            allow(POST, "/api/reservations/{id}/cancel", "", CUSTOMER, ADMIN));

    private static final List<Endpoint> TOOLS = List.of(
            allow(GET, "/v3/api-docs", "", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/swagger-ui/index.html", "", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/actuator/health", "", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/actuator/info", "", ANONYMOUS, CUSTOMER, ORGANIZER, ADMIN),
            allow(GET, "/actuator/metrics", "", ADMIN));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @ParameterizedTest(name = "{0} as {1}")
    @MethodSource("everyEndpointWithEveryCaller")
    void onlyTheListedRolesGetIn(Endpoint endpoint, Caller caller) throws Exception {
        int status = mvc.perform(requestTo(endpoint, caller)).andReturn().getResponse().getStatus();

        if (endpoint.allowed().contains(caller)) {
            assertThat(status).isNotIn(401, 403).isLessThan(500);
        } else {
            assertThat(status).isEqualTo(caller == ANONYMOUS ? 401 : 403);
        }
    }

    /** A new endpoint fails this test until somebody has decided who may use it. */
    @Test
    void everyEndpointIsListed() {
        Set<String> existing = mappings.getHandlerMethods().entrySet().stream()
                .filter(entry -> entry.getValue()
                        .getBeanType()
                        .getPackageName()
                        .startsWith(TicketingApplication.class.getPackageName()))
                .flatMap(entry -> entry.getKey().getMethodsCondition().getMethods().stream()
                        .flatMap(method -> entry.getKey().getPatternValues().stream()
                                .map(path -> method + " " + path)))
                .collect(Collectors.toSet());

        assertThat(API).extracting(Endpoint::toString).containsExactlyInAnyOrderElementsOf(existing);
    }

    private static Stream<Arguments> everyEndpointWithEveryCaller() {
        return Stream.of(API, TOOLS)
                .flatMap(List::stream)
                .flatMap(endpoint -> Arrays.stream(Caller.values()).map(caller -> Arguments.of(endpoint, caller)));
    }

    private MockHttpServletRequestBuilder requestTo(Endpoint endpoint, Caller caller) {
        Object[] ids = endpoint.path().contains("{") ? new Object[] {UUID.randomUUID()} : new Object[0];
        MockHttpServletRequestBuilder request = request(endpoint.method(), endpoint.path(), ids)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(endpoint.body());
        return caller == ANONYMOUS
                ? request
                : request.header(
                        AUTHORIZATION, testUsers.create(Role.valueOf(caller.name())).bearerToken());
    }

    private static Endpoint allow(HttpMethod method, String path, String body, Caller first, Caller... others) {
        return new Endpoint(method, path, body, EnumSet.of(first, others));
    }

    private record Endpoint(HttpMethod method, String path, String body, Set<Caller> allowed) {

        @Override
        public String toString() {
            return method + " " + path;
        }
    }
}
