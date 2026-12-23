package com.example.ticketing.reservation;

import com.example.ticketing.audit.AuditAction;

/** What can happen to a reservation. The names are used as metric tags, so renaming one breaks dashboards. */
enum ReservationAction {
    CREATED(AuditAction.RESERVATION_CREATED),
    CONFIRMED(AuditAction.RESERVATION_CONFIRMED),
    CANCELLED(AuditAction.RESERVATION_CANCELLED),
    EXPIRED(AuditAction.RESERVATION_EXPIRED);

    private final AuditAction auditAction;

    ReservationAction(AuditAction auditAction) {
        this.auditAction = auditAction;
    }

    AuditAction auditAction() {
        return auditAction;
    }
}
