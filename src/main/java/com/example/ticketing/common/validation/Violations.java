package com.example.ticketing.common.validation;

import jakarta.validation.ConstraintValidatorContext;

/** For constraints that compare several fields. */
public final class Violations {

    private Violations() {}

    /** Reports the problem on one field instead of on the whole object. */
    public static void reportOn(String field, ConstraintValidatorContext context) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                .addPropertyNode(field)
                .addConstraintViolation();
    }
}
