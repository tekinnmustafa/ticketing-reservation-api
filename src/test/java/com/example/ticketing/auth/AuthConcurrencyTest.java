package com.example.ticketing.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.UnauthorizedException;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.user.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
@Tag("concurrency")
class AuthConcurrencyTest {

    private static final int THREADS = 20;
    private static final String PASSWORD = "correct-password";

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository users;

    @Autowired
    private RefreshTokenRepository refreshTokens;

    private final String email = "user-" + UUID.randomUUID() + "@example.com";

    @Test
    void anEmailCanBeRegisteredOnlyOnce() throws InterruptedException {
        List<Outcome<UserResponse>> outcomes = Concurrently.run(
                THREADS, () -> authService.register(new RegisterRequest(email, PASSWORD, null)));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
        assertThat(outcomes)
                .filteredOn(outcome -> !outcome.succeeded())
                .allSatisfy(outcome -> assertThat(outcome.failure()).isInstanceOf(ConflictException.class));
    }

    @Test
    void aRefreshTokenCanBeUsedOnlyOnce() throws InterruptedException {
        authService.register(new RegisterRequest(email, PASSWORD, null));
        String token = authService.login(new LoginRequest(email, PASSWORD)).refreshToken();

        List<Outcome<TokenResponse>> outcomes =
                Concurrently.run(THREADS, () -> authService.refresh(new RefreshRequest(token)));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
        assertThat(outcomes)
                .filteredOn(outcome -> !outcome.succeeded())
                .allSatisfy(outcome -> assertThat(outcome.failure()).isInstanceOf(UnauthorizedException.class));
        // The other calls count as reuse, so even the token that the winner received is revoked.
        UUID userId = users.findByEmail(email).orElseThrow().getId();
        assertThat(refreshTokens.findAll())
                .filteredOn(stored -> stored.getUserId().equals(userId))
                .hasSize(2)
                .allSatisfy(stored -> assertThat(stored.getRevokedAt()).isNotNull());
    }
}
