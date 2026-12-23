package com.example.ticketing.idempotency;

/** @param replayed whether the response comes from an earlier request instead of a new execution */
public record IdempotentResult<T>(int httpStatus, T body, boolean replayed) {}
