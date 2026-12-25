package com.example.ticketing.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpHeaders.RETRY_AFTER;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.event.Event;
import com.example.ticketing.reservation.ReservationRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The period is so long that no request comes back during a test. Every test uses its own addresses or users. */
@IntegrationTest
@TestPropertySource(
        properties = {
            "app.rate-limit.authentication.requests=3",
            "app.rate-limit.authentication.period=1h",
            "app.rate-limit.reservation.requests=3",
            "app.rate-limit.reservation.period=1h"
        })
class RateLimitTest {

    private static final String LOGIN = "{\"email\": \"nobody@example.com\", \"password\": \"wrong-password\"}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @Autowired
    private ReservationRepository reservations;

    @Test
    void slowsDownPasswordGuessing() throws Exception {
        for (int i = 0; i < 3; i++) {
            auth("login", LOGIN, "10.0.0.1").andExpect(status().isUnauthorized());
        }

        assertRejected(auth("login", LOGIN, "10.0.0.1"));
        auth("login", LOGIN, "10.0.0.2").andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @CsvSource({"register,10.0.1.1", "login,10.0.1.2", "refresh,10.0.1.3", "logout,10.0.1.4"})
    void protectsEveryAuthenticationEndpoint(String endpoint, String ip) throws Exception {
        for (int i = 0; i < 3; i++) {
            auth(endpoint, "{}", ip).andExpect(status().isBadRequest());
        }

        assertRejected(auth(endpoint, "{}", ip));
    }

    @Test
    void aForgedForwardedHeaderDoesNotGrantANewAllowance() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(authRequest("login", LOGIN, "10.0.2.1").header("X-Forwarded-For", "203.0.113." + i));
        }

        assertRejected(mvc.perform(
                authRequest("login", LOGIN, "10.0.2.1").header("X-Forwarded-For", "203.0.113.99")));
    }

    @Test
    void limitsReservationsPerUserAndNotPerAddress() throws Exception {
        Event event = testEvents.published(testUsers.create(Role.ORGANIZER), 100);
        TestUser busy = testUsers.create(Role.CUSTOMER);
        for (int i = 0; i < 3; i++) {
            reserve(event, busy).andExpect(status().isCreated());
        }

        assertRejected(reserve(event, busy));
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(3);
        reserve(event, testUsers.create(Role.CUSTOMER)).andExpect(status().isCreated());
    }

    private static void assertRejected(ResultActions response) throws Exception {
        response.andExpect(status().isTooManyRequests())
                .andExpect(header().string(RETRY_AFTER, matchesPattern("[1-9][0-9]*")))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }

    private ResultActions auth(String endpoint, String json, String ip) throws Exception {
        return mvc.perform(authRequest(endpoint, json, ip));
    }

    private static MockHttpServletRequestBuilder authRequest(String endpoint, String json, String ip) {
        return post("/api/auth/" + endpoint)
                .remoteAddress(ip)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }

    private ResultActions reserve(Event event, TestUser user) throws Exception {
        return mvc.perform(post("/api/events/" + event.getId() + "/reservations")
                .header(AUTHORIZATION, user.bearerToken())
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seats\": 1}"));
    }
}
