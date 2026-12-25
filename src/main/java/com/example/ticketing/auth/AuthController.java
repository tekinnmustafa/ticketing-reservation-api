package com.example.ticketing.auth;

import com.example.ticketing.common.ratelimit.RateLimitPolicy;
import com.example.ticketing.common.ratelimit.RateLimited;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
@SecurityRequirements // None: these endpoints work without an access token
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "Registers a customer or an organizer")
    @PostMapping("/register")
    @RateLimited(RateLimitPolicy.AUTHENTICATION)
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @Operation(summary = "Issues an access token and a refresh token")
    @PostMapping("/login")
    @RateLimited(RateLimitPolicy.AUTHENTICATION)
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @Operation(
            summary = "Exchanges a refresh token for new tokens",
            description = "Every refresh token works once. Using it again ends the whole session.")
    @PostMapping("/refresh")
    @RateLimited(RateLimitPolicy.AUTHENTICATION)
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request);
    }

    @Operation(
            summary = "Ends the session of a refresh token",
            description = "None of its refresh tokens works any more. The last access token expires by itself. "
                    + "Other sessions of the user go on, and repeating the request changes nothing.")
    @PostMapping("/logout")
    @RateLimited(RateLimitPolicy.AUTHENTICATION)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request);
    }
}
