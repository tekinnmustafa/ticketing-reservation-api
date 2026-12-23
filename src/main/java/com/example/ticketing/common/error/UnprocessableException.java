package com.example.ticketing.common.error;

/** The request is well-formed, but contradicts something the client sent earlier. */
public final class UnprocessableException extends DomainException {

    public UnprocessableException(ErrorCode code, String message) {
        super(code, message);
    }
}
