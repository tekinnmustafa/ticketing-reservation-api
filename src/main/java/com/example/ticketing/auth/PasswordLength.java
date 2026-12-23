package com.example.ticketing.auth;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * BCrypt only processes 72 bytes, so longer passwords are rejected instead of silently weakened. {@code @Size} cannot
 * check that: it counts characters, and one character can take four bytes.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PasswordLength.Validator.class)
@interface PasswordLength {

    int MIN_CHARACTERS = 8;
    int MAX_BYTES = 72;

    String message() default "must have at least " + MIN_CHARACTERS + " characters and at most " + MAX_BYTES + " bytes";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<PasswordLength, String> {

        @Override
        public boolean isValid(String password, ConstraintValidatorContext context) {
            return password == null
                    || (password.length() >= MIN_CHARACTERS
                            && password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES);
        }
    }
}
