package com.example.ticketing.reservation;

import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.audit.AuditService;
import com.example.ticketing.common.error.ForbiddenException;
import com.example.ticketing.common.error.NotFoundException;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.web.PageQuery;
import com.example.ticketing.common.web.PageResponse;
import com.example.ticketing.event.Event;
import com.example.ticketing.event.EventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Guarantees that an event is never oversold. The rule behind it: whatever raises the number of occupied seats or
 * lowers the capacity must hold the lock of the event. Only {@link #reserve} and the update of an event do that.
 * Confirming keeps the seats occupied and cancelling frees them, so these only lock the reservation itself.
 */
@Service
public class ReservationService {

    private static final int EXPIRY_BATCH_SIZE = 100;

    /** The id breaks ties. Without it, reservations of the same moment could move between pages. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final ReservationRepository reservations;
    private final EventRepository events;
    private final AuditService audit;
    private final ApplicationEventPublisher publisher;
    private final ReservationProperties properties;
    private final Clock clock;

    public ReservationService(
            ReservationRepository reservations,
            EventRepository events,
            AuditService audit,
            ApplicationEventPublisher publisher,
            ReservationProperties properties,
            Clock clock) {
        this.reservations = reservations;
        this.events = events;
        this.audit = audit;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Locks the event, counts the occupied seats and only then reserves. READ_COMMITTED is essential: the count must
     * include what others committed while this transaction waited for the lock. REPEATABLE_READ would count on a
     * snapshot from before the wait, and oversell despite the lock.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse reserve(UUID eventId, CreateReservationRequest request, CurrentUser user) {
        Event event = events.findByIdForUpdate(eventId).orElseThrow(() -> new NotFoundException("Event not found"));
        // Not before: the event may have started while this transaction waited for the lock
        Instant now = clock.instant();
        event.requireBookable(now);
        if (event.hasCustomerLimit()) {
            event.requireWithinCustomerLimit(
                    reservations.occupiedSeatsOfCustomer(eventId, user.id()), request.seats());
        }
        event.requireFreeSeats(reservations.occupiedSeats(eventId), request.seats());

        Reservation reservation = reservations.save(new Reservation(eventId, user.id(), request.seats(), now));
        recordAction(user.id(), ReservationAction.CREATED, reservation);
        return ReservationResponse.from(reservation);
    }

    @Transactional(readOnly = true)
    public ReservationResponse get(UUID reservationId, CurrentUser user) {
        return ReservationResponse.from(requireAccessible(reservations.findById(reservationId), user));
    }

    /** Admins get the reservations of everybody, customers only their own. */
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> list(PageQuery page, CurrentUser user) {
        Pageable pageable = page.toPageable(NEWEST_FIRST);
        Page<Reservation> found =
                user.isAdmin() ? reservations.findAll(pageable) : reservations.findByUserId(user.id(), pageable);
        return PageResponse.of(found, ReservationResponse::from);
    }

    @Transactional
    public ReservationResponse confirm(UUID reservationId, CurrentUser user) {
        Reservation reservation = requireAccessible(reservations.findByIdForUpdate(reservationId), user);
        if (reservation.confirm(clock.instant(), properties.pendingTtl())) {
            recordAction(user.id(), ReservationAction.CONFIRMED, reservation);
        }
        return ReservationResponse.from(reservation);
    }

    @Transactional
    public ReservationResponse cancel(UUID reservationId, CurrentUser user) {
        Reservation reservation = requireAccessible(reservations.findByIdForUpdate(reservationId), user);
        if (reservation.cancel()) {
            recordAction(user.id(), ReservationAction.CANCELLED, reservation);
        }
        return ReservationResponse.from(reservation);
    }

    /**
     * Cancels one batch of reservations that were not confirmed in time. Their seats stay occupied until this has
     * happened. Ignoring overdue reservations when counting seats would be simpler, but then a confirmation that
     * started in time could finish at the same moment in which its seats are sold to somebody else.
     *
     * @return whether there may be more overdue reservations
     */
    @Transactional
    public boolean expireOverdueBatch() {
        Instant cutoff = clock.instant().minus(properties.pendingTtl());
        List<Reservation> overdue = reservations.findOverdueForUpdate(cutoff, Limit.of(EXPIRY_BATCH_SIZE));
        for (Reservation reservation : overdue) {
            reservation.cancel();
            recordAction(null, ReservationAction.EXPIRED, reservation);
        }
        return overdue.size() == EXPIRY_BATCH_SIZE;
    }

    private static Reservation requireAccessible(Optional<Reservation> found, CurrentUser user) {
        Reservation reservation = found.orElseThrow(() -> new NotFoundException("Reservation not found"));
        if (!user.canManageResourceOf(reservation.getUserId())) {
            throw new ForbiddenException("Only the owner or an admin can access this reservation");
        }
        return reservation;
    }

    private void recordAction(UUID actorId, ReservationAction action, Reservation reservation) {
        audit.log(actorId, action.auditAction(), AuditResourceType.RESERVATION, reservation.getId());
        publisher.publishEvent(new ReservationChanged(action));
    }
}
