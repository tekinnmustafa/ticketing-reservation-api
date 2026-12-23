package com.example.ticketing.common.error;

/** Stable, machine-readable error codes. Clients branch on these, never on the human-readable text. */
public enum ErrorCode {
    // Request problems
    INVALID_REQUEST,
    VALIDATION_FAILED,
    RESOURCE_NOT_FOUND,

    // Business rules
    EVENT_ALREADY_PUBLISHED,
    EVENT_ALREADY_STARTED,
    INVALID_RESERVATION_STATE,

    // Everything unexpected
    INTERNAL_ERROR
}
