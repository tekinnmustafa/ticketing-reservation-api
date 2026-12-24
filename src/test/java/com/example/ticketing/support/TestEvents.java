package com.example.ticketing.support;

import com.example.ticketing.event.Event;
import com.example.ticketing.event.EventRepository;
import com.example.ticketing.support.TestUsers.TestUser;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.test.context.TestComponent;

/** Creates events directly in the database, also in states that the API does not allow. */
@TestComponent
public class TestEvents {

    private final EventRepository events;

    TestEvents(EventRepository events) {
        this.events = events;
    }

    public Event draft(TestUser owner, int capacity) {
        return events.save(startingAt(Instant.now().plus(Duration.ofDays(30)), owner, capacity));
    }

    public Event published(TestUser owner, int capacity) {
        return savePublished(startingAt(Instant.now().plus(Duration.ofDays(30)), owner, capacity));
    }

    public Event publishedWithLimit(TestUser owner, int capacity, int maxSeatsPerCustomer) {
        Event event = startingAt(Instant.now().plus(Duration.ofDays(30)), owner, capacity);
        event.limitSeatsPerCustomer(maxSeatsPerCustomer);
        return savePublished(event);
    }

    public Event alreadyStarted(TestUser owner, int capacity) {
        return startingIn(Duration.ofSeconds(-1), owner, capacity);
    }

    public Event startingIn(Duration delay, TestUser owner, int capacity) {
        return savePublished(startingAt(Instant.now().plus(delay), owner, capacity));
    }

    private Event savePublished(Event event) {
        event.publish(event.getStartsAt().minusSeconds(1));
        return events.save(event);
    }

    private static Event startingAt(Instant start, TestUser owner, int capacity) {
        return new Event(owner.id(), "Concert", "Main Hall", start, start.plus(Duration.ofHours(2)), capacity);
    }
}
