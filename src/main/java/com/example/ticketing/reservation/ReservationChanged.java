package com.example.ticketing.reservation;

/** Published inside the transaction that changes a reservation. */
record ReservationChanged(ReservationAction action) {}
