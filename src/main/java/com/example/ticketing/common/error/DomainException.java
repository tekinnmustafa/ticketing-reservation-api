package com.example.ticketing.common.error;

/**
 * Base of all expected business failures. It knows nothing about HTTP: {@link GlobalExceptionHandler} picks the
 * status from the subtype. Being sealed, a new subtype does not compile until the handler covers it.
 */
public abstract sealed class DomainException extends RuntimeException
        permits ConflictException,
                ForbiddenException,
                NotFoundException,
                UnauthorizedException,
                UnprocessableException {

    private final ErrorCode code;

    protected DomainException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
