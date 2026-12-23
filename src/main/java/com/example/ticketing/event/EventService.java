package com.example.ticketing.event;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.audit.AuditService;
import com.example.ticketing.common.error.ForbiddenException;
import com.example.ticketing.common.error.NotFoundException;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.web.PageQuery;
import com.example.ticketing.common.web.PageResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EventService {

    /** The id breaks ties. Without it, events with the same start could move between pages. */
    private static final Sort BY_START = Sort.by("startsAt", "id");

    private final EventRepository events;
    private final SeatOccupancy seatOccupancy;
    private final AuditService audit;
    private final Clock clock;

    public EventService(EventRepository events, SeatOccupancy seatOccupancy, AuditService audit, Clock clock) {
        this.events = events;
        this.seatOccupancy = seatOccupancy;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public EventResponse create(CreateEventRequest request, CurrentUser user) {
        Event event = events.save(new Event(
                user.id(),
                request.title(),
                request.venue(),
                request.startsAt(),
                request.endsAt(),
                request.capacity()));
        recordAction(user, AuditAction.EVENT_CREATED, event);
        return EventResponse.from(event);
    }

    /** Needs READ_COMMITTED for the same reason as a reservation: it counts occupied seats after waiting for a lock. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventResponse update(UUID eventId, UpdateEventRequest request, CurrentUser user) {
        Event event = lockManageableEvent(eventId, user);
        event.requireVersion(request.version());
        event.update(request.title(), request.venue(), request.startsAt(), request.endsAt(), clock.instant());
        event.changeCapacity(request.capacity(), seatOccupancy.occupiedSeats(eventId));
        recordAction(user, AuditAction.EVENT_UPDATED, event);
        return flushAndMap(event);
    }

    @Transactional
    public EventResponse publish(UUID eventId, CurrentUser user) {
        Event event = lockManageableEvent(eventId, user);
        event.publish(clock.instant());
        recordAction(user, AuditAction.EVENT_PUBLISHED, event);
        return flushAndMap(event);
    }

    /** Only drafts can be deleted: a published event may already have reservations. */
    @Transactional
    public void delete(UUID eventId, CurrentUser user) {
        Event event = lockManageableEvent(eventId, user);
        event.requireDraft();
        events.delete(event);
        recordAction(user, AuditAction.EVENT_DELETED, event);
    }

    /** Published events are visible to every user, drafts only to those who manage them. */
    public EventResponse get(UUID eventId, CurrentUser user) {
        Event event = events.findById(eventId).orElseThrow(EventService::eventNotFound);
        if (!event.isPublished()) {
            requireManager(event, user);
        }
        return EventResponse.from(event);
    }

    /**
     * Lists events including drafts, which is why organizers only ever get their own.
     *
     * @param ownerId optional; admins may pass any owner, organizers only themselves
     */
    public PageResponse<EventResponse> list(UUID ownerId, PageQuery page, CurrentUser user) {
        UUID effectiveOwnerId = ownerId;
        if (!user.isAdmin()) {
            if (ownerId != null && !ownerId.equals(user.id())) {
                throw new ForbiddenException("Organizers can only list their own events");
            }
            effectiveOwnerId = user.id();
        }
        return PageResponse.of(
                events.findAll(EventSpecifications.ownedBy(effectiveOwnerId), page.toPageable(BY_START)),
                EventResponse::from);
    }

    /** Every parameter is optional; {@code from} and {@code to} refer to the start of the event, inclusively. */
    public PageResponse<PublicEventResponse> searchPublished(Instant from, Instant to, String text, PageQuery page) {
        Specification<Event> filter = Specification.allOf(List.of(
                EventSpecifications.isPublished(),
                EventSpecifications.startsAtOrAfter(from),
                EventSpecifications.startsAtOrBefore(to),
                EventSpecifications.titleOrVenueContains(text)));
        return PageResponse.of(events.findAll(filter, page.toPageable(BY_START)), PublicEventResponse::from);
    }

    private Event lockManageableEvent(UUID eventId, CurrentUser user) {
        Event event = events.findByIdForUpdate(eventId).orElseThrow(EventService::eventNotFound);
        requireManager(event, user);
        return event;
    }

    private static void requireManager(Event event, CurrentUser user) {
        if (!user.isAdmin() && !event.isOwnedBy(user.id())) {
            throw new ForbiddenException("Only the owner or an admin can access this event");
        }
    }

    /** Hibernate increases the version when it writes, so the response must not be built before that. */
    private EventResponse flushAndMap(Event event) {
        events.flush();
        return EventResponse.from(event);
    }

    private void recordAction(CurrentUser user, AuditAction action, Event event) {
        audit.record(user.id(), action, AuditResourceType.EVENT, event.getId());
    }

    private static NotFoundException eventNotFound() {
        return new NotFoundException("Event not found");
    }
}
