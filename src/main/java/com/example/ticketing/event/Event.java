package com.example.ticketing.event;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "events")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID ownerId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 200)
    private String venue;

    @Column(nullable = false)
    private Instant startsAt;

    @Column(nullable = false)
    private Instant endsAt;

    @Column(nullable = false)
    private int capacity;

    /** Null means no limit. */
    @Column
    private Integer maxSeatsPerCustomer;

    @Column(nullable = false)
    private boolean published;

    @Version
    @Column(nullable = false)
    private long version;

    protected Event() {
        // Required by JPA
    }

    /** Creates an unpublished draft. */
    public Event(UUID ownerId, String title, String venue, Instant startsAt, Instant endsAt, int capacity) {
        this.ownerId = ownerId;
        this.title = title;
        this.venue = venue;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.capacity = capacity;
    }

    public void publish(Instant now) {
        requireDraft();
        if (hasStarted(now)) {
            throw new ConflictException(
                    ErrorCode.EVENT_ALREADY_STARTED, "An event that has started cannot be published");
        }
        this.published = true;
    }

    public void update(String newTitle, String newVenue, Instant newStartsAt, Instant newEndsAt, Instant now) {
        if (published && hasStarted(now)) {
            throw new ConflictException(ErrorCode.EVENT_ALREADY_STARTED, "An event that has started cannot be changed");
        }
        this.title = newTitle;
        this.venue = newVenue;
        this.startsAt = newStartsAt;
        this.endsAt = newEndsAt;
    }

    /**
     * Prevents lost updates: whoever edits an outdated copy has to reload it first. The comparison is explicit because
     * {@code @Version} alone only detects changes since this transaction loaded the event, not since the client did.
     */
    public void requireVersion(long expectedVersion) {
        if (version != expectedVersion) {
            throw new ConflictException(
                    ErrorCode.VERSION_CONFLICT, "The event was changed in the meantime; reload it and try again");
        }
    }

    public void requireDraft() {
        if (published) {
            throw new ConflictException(ErrorCode.EVENT_ALREADY_PUBLISHED, "Event is already published");
        }
    }

    public void requireBookable(Instant now) {
        if (!published) {
            throw new ConflictException(ErrorCode.EVENT_NOT_PUBLISHED, "Event is not published yet");
        }
        if (hasStarted(now)) {
            throw new ConflictException(ErrorCode.EVENT_ALREADY_STARTED, "Event has already started");
        }
    }

    public void requireFreeSeats(long occupiedSeats, int requestedSeats) {
        long freeSeats = capacity - occupiedSeats;
        if (requestedSeats > freeSeats) {
            throw new ConflictException(
                    ErrorCode.INSUFFICIENT_SEATS, "Not enough free seats: %d left".formatted(freeSeats));
        }
    }

    /** @param seatsOfCustomer the seats the customer already occupies at this event */
    public void requireWithinCustomerLimit(long seatsOfCustomer, int requestedSeats) {
        if (hasCustomerLimit() && seatsOfCustomer + requestedSeats > maxSeatsPerCustomer) {
            throw new ConflictException(
                    ErrorCode.CUSTOMER_SEAT_LIMIT_EXCEEDED,
                    "At most %d seats per customer, you already have %d"
                            .formatted(maxSeatsPerCustomer, seatsOfCustomer));
        }
    }

    public boolean hasCustomerLimit() {
        return maxSeatsPerCustomer != null;
    }

    /**
     * Applies to new reservations only: whoever already has more seats keeps them.
     *
     * @param newLimit null for no limit
     */
    public void limitSeatsPerCustomer(Integer newLimit) {
        this.maxSeatsPerCustomer = newLimit;
    }

    /** Lowering the capacity below what is already taken would oversell the event just like an extra reservation. */
    public void changeCapacity(int newCapacity, long occupiedSeats) {
        if (newCapacity < occupiedSeats) {
            throw new ConflictException(
                    ErrorCode.CAPACITY_BELOW_OCCUPIED_SEATS,
                    "Capacity cannot be lower than the %d occupied seats".formatted(occupiedSeats));
        }
        this.capacity = newCapacity;
    }

    public boolean hasStarted(Instant now) {
        return !startsAt.isAfter(now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getTitle() {
        return title;
    }

    public String getVenue() {
        return venue;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public int getCapacity() {
        return capacity;
    }

    public Integer getMaxSeatsPerCustomer() {
        return maxSeatsPerCustomer;
    }

    public boolean isPublished() {
        return published;
    }

    public long getVersion() {
        return version;
    }
}
