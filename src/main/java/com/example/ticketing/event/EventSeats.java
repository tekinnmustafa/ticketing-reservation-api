package com.example.ticketing.event;

/** Implemented by requests that contain a capacity and a limit per customer, which are then validated together. */
@LimitWithinCapacity
interface EventSeats {

    Integer capacity();

    Integer maxSeatsPerCustomer();
}
