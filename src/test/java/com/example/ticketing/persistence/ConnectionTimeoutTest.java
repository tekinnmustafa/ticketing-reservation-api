package com.example.ticketing.persistence;

import static com.example.ticketing.support.ReservationRequests.IDEMPOTENCY_KEY;
import static com.example.ticketing.support.ReservationRequests.reservationRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.RETRY_AFTER;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.example.ticketing.event.Event;
import com.example.ticketing.reservation.ReservationRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import java.sql.Connection;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

/** For a request, a database that is down looks the same: it does not get a connection in time. */
@IntegrationTest
@TestPropertySource(
        properties = {
            "spring.datasource.hikari.maximum-pool-size=2",
            "spring.datasource.hikari.connection-timeout=250"
        })
class ConnectionTimeoutTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @Test
    void aRequestThatGetsNoConnectionIsAskedToTryAgain() throws Exception {
        Event event = testEvents.published(testUsers.create(Role.ORGANIZER), 10);
        TestUser customer = testUsers.create(Role.CUSTOMER);
        RequestBuilder reservation = reservationRequest(event, 1, customer)
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString());

        try (Connection first = dataSource.getConnection();
                Connection second = dataSource.getConnection()) {
            assertThat(first).isNotSameAs(second);

            assertTemporarilyUnavailable(responseTo(reservation));
            assertTemporarilyUnavailable(responseTo(get("/api/events/public")));
        }

        assertThat(reservations.occupiedSeats(event.getId())).isZero();
        assertThat(responseTo(reservation).getStatus()).isEqualTo(201);
    }

    private MockHttpServletResponse responseTo(RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static void assertTemporarilyUnavailable(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader(RETRY_AFTER)).isEqualTo("5");
        assertThat(response.getContentAsString()).contains("TEMPORARILY_UNAVAILABLE");
    }
}
