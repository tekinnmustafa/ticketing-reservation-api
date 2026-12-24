package com.example.ticketing.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditLog;
import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.event.Event;
import com.example.ticketing.idempotency.IdempotencyKey;
import com.example.ticketing.idempotency.IdempotencyStatus;
import com.example.ticketing.reservation.Reservation;
import com.example.ticketing.reservation.ReservationStatus;
import com.example.ticketing.support.TestDatabaseInitializer;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Runs the real Flyway migration and lets Hibernate validate the entities against it, then checks that values
 * survive a round trip and that the database itself enforces the critical constraints.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@ContextConfiguration(initializers = TestDatabaseInitializer.class)
class SchemaMappingTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:15:30.123456Z");

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void storesUsersWithRoles() {
        User saved = entityManager.persistAndFlush(
                new User("  Ada@Example.COM ", "hash", Set.of(Role.ORGANIZER, Role.CUSTOMER), NOW));
        entityManager.clear();

        User found = entityManager.find(User.class, saved.getId());

        assertThat(found.getEmail()).isEqualTo("ada@example.com");
        assertThat(found.getRoles()).containsExactlyInAnyOrder(Role.ORGANIZER, Role.CUSTOMER);
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getLastLoginAt()).isNull();
    }

    @Test
    void rejectsEmailsThatDifferOnlyInCase() {
        persistUser("ada@example.com");

        assertThatExceptionOfType(ConstraintViolationException.class)
                .isThrownBy(() -> persistUser("ADA@example.com"));
    }

    @Test
    void increasesTheEventVersionOnUpdate() {
        Event event = persistEvent(persistUser("owner@example.com"), 10);
        assertThat(event.getVersion()).isZero();

        event.publish(NOW);
        entityManager.flush();
        entityManager.clear();

        Event found = entityManager.find(Event.class, event.getId());
        assertThat(found.isPublished()).isTrue();
        assertThat(found.getVersion()).isEqualTo(1);
    }

    @Test
    void rejectsEventsWithoutCapacity() {
        UUID ownerId = persistUser("owner@example.com");

        assertThatExceptionOfType(ConstraintViolationException.class).isThrownBy(() -> persistEvent(ownerId, 0));
    }

    @Test
    void rejectsALimitOfZeroSeatsPerCustomer() {
        Event event = persistEvent(persistUser("organizer@example.com"), 10);
        event.limitSeatsPerCustomer(0);

        assertThatExceptionOfType(ConstraintViolationException.class).isThrownBy(entityManager::flush);
    }

    @Test
    void storesReservations() {
        UUID userId = persistUser("customer@example.com");
        Event event = persistEvent(userId, 10);
        Reservation saved = entityManager.persistAndFlush(new Reservation(event.getId(), userId, 3, NOW));
        saved.confirm(NOW, Duration.ofMinutes(15));
        entityManager.flush();
        entityManager.clear();

        Reservation found = entityManager.find(Reservation.class, saved.getId());

        assertThat(found.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(found.getSeats()).isEqualTo(3);
        assertThat(found.getEventId()).isEqualTo(event.getId());
    }

    @Test
    void storesCompletedIdempotencyKeys() {
        IdempotencyKey saved = persistKey(persistUser("customer@example.com"), "key-1");
        saved.complete(201, "{\"id\":1}", "b".repeat(64));
        entityManager.flush();
        entityManager.clear();

        IdempotencyKey found = entityManager.find(IdempotencyKey.class, saved.getId());

        assertThat(found.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(found.getResponseStatus()).isEqualTo(201);
        assertThat(found.getResponseBody()).isEqualTo("{\"id\":1}");
        assertThat(found.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofHours(24)));
    }

    @Test
    void idempotencyKeysAreUniquePerUser() {
        UUID firstUser = persistUser("first@example.com");
        UUID secondUser = persistUser("second@example.com");
        persistKey(firstUser, "same-key");
        persistKey(secondUser, "same-key");

        assertThatExceptionOfType(ConstraintViolationException.class)
                .isThrownBy(() -> persistKey(firstUser, "same-key"));
    }

    @Test
    void storesAuditLogsWithoutAnActor() {
        AuditLog saved = entityManager.persistAndFlush(
                new AuditLog(
                null, AuditAction.LOGIN_FAILED, AuditResourceType.USER, null, "2001:db8::1", "curl/8", NOW));
        entityManager.clear();

        assertThat(entityManager.find(AuditLog.class, saved.getId()).getIp()).isEqualTo("2001:db8::1");
    }

    private UUID persistUser(String email) {
        return entityManager
                .persistAndFlush(new User(email, "hash", Set.of(Role.CUSTOMER), NOW))
                .getId();
    }

    private Event persistEvent(UUID ownerId, int capacity) {
        Instant startsAt = NOW.plus(Duration.ofDays(30));
        return entityManager.persistAndFlush(
                new Event(ownerId, "Concert", "Main Hall", startsAt, startsAt.plus(Duration.ofHours(2)), capacity));
    }

    private IdempotencyKey persistKey(UUID userId, String key) {
        return entityManager.persistAndFlush(new IdempotencyKey(
                userId, key, "POST /api/events/{id}/reservations", "a".repeat(64), NOW, Duration.ofHours(24)));
    }
}
