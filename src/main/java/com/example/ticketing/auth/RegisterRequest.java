package com.example.ticketing.auth;

import com.example.ticketing.user.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param email normalized before it is validated, because lower case can be longer: "İ" becomes two characters
 * @param role optional, CUSTOMER by default
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank
                @PasswordLength
                @Schema(minLength = PasswordLength.MIN_CHARACTERS, maxLength = PasswordLength.MAX_BYTES)
                String password,
        RegistrationRole role) {

    public RegisterRequest {
        email = email == null ? null : User.normalizeEmail(email);
        role = role == null ? RegistrationRole.CUSTOMER : role;
    }
}
