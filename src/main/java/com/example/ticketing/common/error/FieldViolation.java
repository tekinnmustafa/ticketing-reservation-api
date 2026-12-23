package com.example.ticketing.common.error;

/** One rejected input value, reported in the {@code errors} member of a validation problem. */
public record FieldViolation(String field, String message) {}
