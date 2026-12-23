package com.example.ticketing.event;

import java.util.UUID;

/**
 * Tells how many seats of an event are taken. Events need this number before their capacity can be reduced, but must
 * not depend on reservations, which already depend on events. The reservation package implements this interface.
 */
public interface SeatOccupancy {

    /** Only reliable while the caller holds the lock of {@link EventRepository#findByIdForUpdate}. */
    long occupiedSeats(UUID eventId);
}
