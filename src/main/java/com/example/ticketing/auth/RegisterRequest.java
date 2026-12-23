package com.example.ticketing.auth;

import com.example.ticketing.common.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param password BCrypt only processes 72 bytes, so longer passwords are rejected instead of silently weakened
 * @param role optional, CUSTOMER by default
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank
                @Size(min = 8, max = 72, message = "must be {min} to {max} characters long")
                @MaxUtf8Bytes(72)
                String password,
        RegistrationRole role) {

    public RegisterRequest {
        role = role == null ? RegistrationRole.CUSTOMER : role;
    }
}
