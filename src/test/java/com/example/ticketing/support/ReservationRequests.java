package com.example.ticketing.support;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.ticketing.event.Event;
import com.example.ticketing.support.TestUsers.TestUser;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Builds HTTP requests that reserve seats. The idempotency key is left to the tests, because some depend on it. */
public final class ReservationRequests {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private ReservationRequests() {}

    public static MockHttpServletRequestBuilder reservationRequest(Event event, int seats, TestUser user) {
        return reservationRequest(event.getId(), "{\"seats\": %d}".formatted(seats), user);
    }

    /** Takes the body as text, so it can also be invalid. */
    public static MockHttpServletRequestBuilder reservationRequest(UUID eventId, String body, TestUser user) {
        return post("/api/events/" + eventId + "/reservations")
                .header(AUTHORIZATION, user.bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
