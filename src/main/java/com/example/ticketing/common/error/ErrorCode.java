package com.example.ticketing.common.error;

/** Stable, machine-readable error codes. Clients branch on these, never on the human-readable text. */
public enum ErrorCode {
    // Request problems
    INVALID_REQUEST,
    VALIDATION_FAILED,
    RESOURCE_NOT_FOUND,

    // Authentication and authorization
    UNAUTHENTICATED,
    ACCESS_DENIED,
    INVALID_CREDENTIALS,
    INVALID_REFRESH_TOKEN,

    // Business rules
    EMAIL_ALREADY_REGISTERED,
    EVENT_ALREADY_PUBLISHED,
    EVENT_ALREADY_STARTED,
    EVENT_NOT_PUBLISHED,
    CAPACITY_BELOW_OCCUPIED_SEATS,
    INSUFFICIENT_SEATS,
    CUSTOMER_SEAT_LIMIT_EXCEEDED,
    VERSION_CONFLICT,
    INVALID_RESERVATION_STATE,
    IDEMPOTENCY_KEY_REUSED,

    // Worth retrying
    RATE_LIMIT_EXCEEDED,
    TEMPORARILY_UNAVAILABLE,

    // Everything unexpected
    INTERNAL_ERROR
}
