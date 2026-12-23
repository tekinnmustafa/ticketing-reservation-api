package com.example.ticketing.auth;

import java.time.Clock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Only saves space: an expired token is already rejected when it is decoded, before the database is asked. Revoked
 * tokens that have not expired must stay, because they reveal the reuse of a stolen token.
 */
@Component
public class RefreshTokenCleanupJob {

    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    public RefreshTokenCleanupJob(RefreshTokenRepository refreshTokens, Clock clock) {
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${app.cleanup-interval}", fixedDelayString = "${app.cleanup-interval}")
    public void deleteExpiredTokens() {
        refreshTokens.deleteAllExpired(clock.instant());
    }
}
