package com.example.ticketing.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpHeaders.RETRY_AFTER;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.ticketing.event.Event;
import com.example.ticketing.event.EventRepository;
import com.example.ticketing.reservation.ReservationRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Every database reports a lock timeout in its own way, so this has to be tried with a real lock. */
@IntegrationTest
@TestPropertySource(properties = "test.lock-timeout-ms=300")
class LockTimeoutTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EventRepository events;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @Test
    void aRequestThatWaitsTooLongForALockIsAskedToTryAgain() throws Exception {
        Event event = testEvents.published(testUsers.create(Role.ORGANIZER), 10);
        TestUser customer = testUsers.create(Role.CUSTOMER);
        String key = UUID.randomUUID().toString();

        MockHttpServletResponse blocked = new TransactionTemplate(transactionManager).execute(status -> {
            events.findByIdForUpdate(event.getId());
            return CompletableFuture.supplyAsync(() -> reserve(event, customer, key))
                    .orTimeout(10, TimeUnit.SECONDS)
                    .join();
        });

        assertThat(blocked.getStatus()).isEqualTo(503);
        assertThat(blocked.getHeader(RETRY_AFTER)).isEqualTo("1");
        assertThat(blocked.getContentAsString()).contains("TEMPORARILY_UNAVAILABLE");
        assertThat(reservations.occupiedSeats(event.getId())).isZero();

        assertThat(reserve(event, customer, key).getStatus()).isEqualTo(201);
    }

    private MockHttpServletResponse reserve(Event event, TestUser customer, String key) {
        try {
            return mvc.perform(post("/api/events/" + event.getId() + "/reservations")
                            .header(AUTHORIZATION, customer.bearerToken())
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"seats\": 1}"))
                    .andReturn()
                    .getResponse();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
