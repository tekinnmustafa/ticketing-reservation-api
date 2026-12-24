package com.example.ticketing.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Instant;

/**
 * Java also reads years like +300000, which PostgreSQL cannot store. Four digits are what RFC 3339 allows, the format
 * that the API promises for dates.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = FourDigitYear.Validator.class)
public @interface FourDigitYear {

    String message() default "must have a year between 0000 and 9999";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<FourDigitYear, Instant> {

        private static final Instant YEAR_0 = Instant.parse("0000-01-01T00:00:00Z");
        private static final Instant YEAR_10000 = Instant.parse("+10000-01-01T00:00:00Z");

        @Override
        public boolean isValid(Instant instant, ConstraintValidatorContext context) {
            return instant == null || (!instant.isBefore(YEAR_0) && instant.isBefore(YEAR_10000));
        }
    }
}
