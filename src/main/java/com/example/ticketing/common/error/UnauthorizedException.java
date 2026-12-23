package com.example.ticketing.common.error;

/** The caller could not prove who they are, for example with a wrong password or a revoked refresh token. */
public final class UnauthorizedException extends DomainException {

    public UnauthorizedException(ErrorCode code, String message) {
        super(code, message);
    }
}
