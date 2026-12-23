package com.example.ticketing.common.error;

/** The caller has the right role, but not for this particular resource. */
public final class ForbiddenException extends DomainException {

    public ForbiddenException(String message) {
        super(ErrorCode.ACCESS_DENIED, message);
    }
}
