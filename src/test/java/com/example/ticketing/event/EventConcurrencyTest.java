package com.example.ticketing.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.user.Role;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
@Tag("concurrency")
class EventConcurrencyTest {

    private static final int THREADS = 20;

    @Autowired
    private EventService eventService;

    @Autowired
    private TestUsers testUsers;

    @Test
    void ofSeveralUpdatesToTheSameVersionOnlyOneWins() throws InterruptedException {
        CurrentUser organizer = testUsers.create(Role.ORGANIZER).asCurrentUser();
        Instant start = Instant.now().plus(Duration.ofDays(30));
        Instant end = start.plus(Duration.ofHours(2));
        EventResponse event = eventService.create(
                new CreateEventRequest("Concert", "Main Hall", start, end, 100, null), organizer);
        UpdateEventRequest update =
                new UpdateEventRequest("Changed", "Main Hall", start, end, 100, null, event.version());

        List<Outcome<EventResponse>> outcomes =
                Concurrently.run(THREADS, () -> eventService.update(event.id(), update, organizer));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
        assertThat(outcomes)
                .filteredOn(outcome -> !outcome.succeeded())
                .allSatisfy(outcome -> assertThat(outcome.failure())
                        .asInstanceOf(type(ConflictException.class))
                        .returns(ErrorCode.VERSION_CONFLICT, ConflictException::getCode));
        assertThat(eventService.get(event.id(), organizer).version()).isEqualTo(event.version() + 1);
    }
}
