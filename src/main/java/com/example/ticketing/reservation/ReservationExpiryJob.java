package com.example.ticketing.reservation;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Releases the seats of abandoned reservations. Safe to run on several instances at once. */
@Component
public class ReservationExpiryJob {

    private final ReservationService reservationService;

    public ReservationExpiryJob(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @Scheduled(
            initialDelayString = "${app.reservation.expiry-check-interval}",
            fixedDelayString = "${app.reservation.expiry-check-interval}")
    public void expireOverdueReservations() {
        boolean moreToDo;
        do {
            moreToDo = reservationService.expireOverdueBatch();
        } while (moreToDo);
    }
}
