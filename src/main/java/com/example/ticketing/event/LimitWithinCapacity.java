package com.example.ticketing.event;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A higher limit would be harmless, but it has no effect and is most likely a typing error. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = LimitWithinCapacity.Validator.class)
@interface LimitWithinCapacity {

    String message() default "must not be greater than the capacity";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<LimitWithinCapacity, EventSeats> {

        @Override
        public boolean isValid(EventSeats seats, ConstraintValidatorContext context) {
            if (seats.capacity() == null || seats.maxSeatsPerCustomer() == null) {
                return true; // A missing capacity is reported by @NotNull, and the limit is optional
            }
            if (seats.maxSeatsPerCustomer() <= seats.capacity()) {
                return true;
            }
            // Report the problem on the field instead of on the whole object
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("maxSeatsPerCustomer")
                    .addConstraintViolation();
            return false;
        }
    }
}
