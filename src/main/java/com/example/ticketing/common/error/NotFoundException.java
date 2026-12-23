package com.example.ticketing.common.error;

public final class NotFoundException extends DomainException {

    public NotFoundException(String message) {
        super(ErrorCode.RESOURCE_NOT_FOUND, message);
    }
}
