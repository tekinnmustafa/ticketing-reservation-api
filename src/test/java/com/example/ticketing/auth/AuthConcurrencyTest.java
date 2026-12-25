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
import org.junit.jupiter.api.RepeatedTest;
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
        assertThat(storedTokens()).hasSize(2);
        assertEveryTokenIsRevoked();
    }

    /** Whichever comes first, the token that the refresh creates must not outlive the logout. */
    @RepeatedTest(10)
    void aLogoutEndsASessionThatIsJustBeingRefreshed() throws InterruptedException {
        authService.register(new RegisterRequest(email, PASSWORD, null));
        String token = authService.login(new LoginRequest(email, PASSWORD)).refreshToken();

        List<Outcome<Object>> outcomes =
                Concurrently.run(List.of(() -> authService.refresh(new RefreshRequest(token)), () -> {
                    authService.logout(new LogoutRequest(token));
                    return null;
                }));

        assertThat(outcomes.get(1).failure()).isNull();
        assertEveryTokenIsRevoked();
    }

    /** A thief presents the old token at the moment in which the user refreshes the current one. */
    @RepeatedTest(10)
    void reuseEndsASessionThatIsJustBeingRefreshed() throws InterruptedException {
        authService.register(new RegisterRequest(email, PASSWORD, null));
        String old = authService.login(new LoginRequest(email, PASSWORD)).refreshToken();
        String current = authService.refresh(new RefreshRequest(old)).refreshToken();

        List<Outcome<TokenResponse>> outcomes = Concurrently.run(List.of(
                () -> authService.refresh(new RefreshRequest(current)),
                () -> authService.refresh(new RefreshRequest(old))));

        assertThat(outcomes.get(1).failure()).isInstanceOf(UnauthorizedException.class);
        assertEveryTokenIsRevoked();
    }

    private void assertEveryTokenIsRevoked() {
        assertThat(storedTokens())
                .isNotEmpty()
                .allSatisfy(stored -> assertThat(stored.getRevokedAt()).isNotNull());
    }

    private List<RefreshToken> storedTokens() {
        UUID userId = users.findByEmail(email).orElseThrow().getId();
        return refreshTokens.findAll().stream()
                .filter(stored -> stored.getUserId().equals(userId))
                .toList();
    }
}
