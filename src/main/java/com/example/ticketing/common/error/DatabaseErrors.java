package com.example.ticketing.common.error;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;

/** Finds out what the database complained about. */
public final class DatabaseErrors {

    private DatabaseErrors() {}

    /**
     * A duplicate can be an expected result of simultaneous requests. All other violations, such as a missing or an
     * overlong value, are mistakes in the application and must not be reported as a duplicate.
     */
    public static boolean isDuplicate(DataIntegrityViolationException exception) {
        return exception.getCause() instanceof ConstraintViolationException violation
                && violation.getKind() == ConstraintKind.UNIQUE;
    }
}
