package com.example.ticketing.reservation;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Counts changes only after their transaction was committed, so that the numbers match the database. */
@Component
class ReservationMetrics {

    private static final String NAME = "ticketing.reservations";

    private final MeterRegistry meters;

    ReservationMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    @TransactionalEventListener
    void count(ReservationChanged change) {
        meters.counter(NAME, "action", change.action().name()).increment();
    }
}
