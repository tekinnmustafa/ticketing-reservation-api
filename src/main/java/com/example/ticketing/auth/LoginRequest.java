package com.example.ticketing.auth;

import com.example.ticketing.common.validation.NoNullCharacter;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank @NoNullCharacter String email, @NotBlank String password) {}
