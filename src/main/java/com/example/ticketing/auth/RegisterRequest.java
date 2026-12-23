package com.example.ticketing.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param role optional, CUSTOMER by default */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank
                @PasswordLength
                @Schema(minLength = PasswordLength.MIN_CHARACTERS, maxLength = PasswordLength.MAX_BYTES)
                String password,
        RegistrationRole role) {

    public RegisterRequest {
        role = role == null ? RegistrationRole.CUSTOMER : role;
    }
}
