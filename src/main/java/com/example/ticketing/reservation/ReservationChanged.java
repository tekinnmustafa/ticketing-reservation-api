package com.example.ticketing.reservation;

import com.example.ticketing.audit.AuditAction;

/** Published inside the transaction that changes a reservation. */
record ReservationChanged(AuditAction action) {}
