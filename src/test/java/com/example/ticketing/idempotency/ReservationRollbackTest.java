package com.example.ticketing.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.example.ticketing.audit.AuditLogRepository;
import com.example.ticketing.event.Event;
import com.example.ticketing.reservation.CreateReservationRequest;
import com.example.ticketing.reservation.ReservationRepository;
import com.example.ticketing.reservation.ReservationService;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestEvents;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.support.TestUsers.TestUser;
import com.example.ticketing.user.Role;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.core.JacksonException;

/** A reservation, its idempotency key, its audit entry and its metric exist together or not at all. */
@IntegrationTest
class ReservationRollbackTest {

    private static final String KEY = "key";
    private static final String ENDPOINT = "POST /test";

    @Autowired
    private IdempotencyExecutor executor;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private IdempotencyKeyRepository keys;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private TestEvents testEvents;

    @MockitoSpyBean
    private AuditLogRepository auditLogs;

    private TestUser customer;
    private Event event;
    private double countedBefore;

    @BeforeEach
    void createEvent() {
        customer = testUsers.create(Role.CUSTOMER);
        event = testEvents.published(testUsers.create(Role.ORGANIZER), 10);
        countedBefore = countedReservations();
    }

    @Test
    void aReservationThatCannotBeAuditedLeavesNothingBehind() {
        doThrow(new IllegalStateException("The audit log is broken")).when(auditLogs).save(any());

        assertThatIllegalStateException().isThrownBy(() -> executeOnce(this::reserve));

        assertNothingWasSaved();
    }

    @Test
    void aResponseThatCannotBeStoredLeavesNothingBehind() {
        assertThatExceptionOfType(JacksonException.class).isThrownBy(() -> executeOnce(() -> {
            reserve();
            return new Unwritable();
        }));

        assertNothingWasSaved();
    }

    @Test
    void theSameKeyWorksAfterAFailure() {
        doThrow(new IllegalStateException("The audit log is broken")).when(auditLogs).save(any());
        assertThatIllegalStateException().isThrownBy(() -> executeOnce(this::reserve));
        reset(auditLogs);

        IdempotentResult<Object> retry = executeOnce(this::reserve);

        assertThat(retry.replayed()).isFalse();
        assertThat(reservations.occupiedSeats(event.getId())).isEqualTo(1);
        assertThat(countedReservations()).isEqualTo(countedBefore + 1);
    }

    private IdempotentResult<Object> executeOnce(Supplier<Object> action) {
        return executor.execute(
                new IdempotentRequest(customer.id(), KEY, ENDPOINT, "payload"), 201, Object.class, action);
    }

    private Object reserve() {
        return reservationService.reserve(event.getId(), new CreateReservationRequest(1), customer.asCurrentUser());
    }

    private void assertNothingWasSaved() {
        assertThat(reservations.occupiedSeats(event.getId())).isZero();
        assertThat(keys.findActive(customer.id(), ENDPOINT, KEY, Instant.now())).isEmpty();
        assertThat(auditLogs.findAll()).noneMatch(entry -> customer.id().equals(entry.getActorId()));
        assertThat(countedReservations()).isEqualTo(countedBefore);
    }

    private double countedReservations() {
        Counter created = meters.find("ticketing.reservations")
                .tag("action", "CREATED")
                .counter();
        return created == null ? 0 : created.count();
    }

    private record Unwritable() {

        @SuppressWarnings("unused") // Called by Jackson
        public String getValue() {
            throw new IllegalStateException("Cannot be converted to JSON");
        }
    }
}
