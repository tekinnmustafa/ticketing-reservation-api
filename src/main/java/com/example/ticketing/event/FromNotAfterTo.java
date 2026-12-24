package com.example.ticketing.event;

import com.example.ticketing.common.validation.Violations;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Such a search finds nothing, which would look as if there were no events. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = FromNotAfterTo.Validator.class)
@interface FromNotAfterTo {

    String message() default "must not be before from";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<FromNotAfterTo, EventSearch> {

        @Override
        public boolean isValid(EventSearch search, ConstraintValidatorContext context) {
            if (search.from() == null || search.to() == null || !search.from().isAfter(search.to())) {
                return true;
            }
            Violations.reportOn("to", context);
            return false;
        }
    }
}
