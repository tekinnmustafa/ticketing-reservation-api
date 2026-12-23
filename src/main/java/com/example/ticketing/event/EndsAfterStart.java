package com.example.ticketing.event;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EndsAfterStart.Validator.class)
@interface EndsAfterStart {

    String message() default "must be after startsAt";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<EndsAfterStart, EventPeriod> {

        @Override
        public boolean isValid(EventPeriod period, ConstraintValidatorContext context) {
            if (period.startsAt() == null || period.endsAt() == null) {
                return true; // Reported by @NotNull
            }
            if (period.endsAt().isAfter(period.startsAt())) {
                return true;
            }
            // Report the problem on the field instead of on the whole object
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("endsAt")
                    .addConstraintViolation();
            return false;
        }
    }
}
