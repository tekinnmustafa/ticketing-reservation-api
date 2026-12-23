package com.example.ticketing.common.error;

/** The request is valid, but the current state of the resource does not allow it. */
public final class ConflictException extends DomainException {

    public ConflictException(ErrorCode code, String message) {
        super(code, message);
    }
}
