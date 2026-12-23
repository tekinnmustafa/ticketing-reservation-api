package com.example.ticketing.idempotency;

import java.time.Clock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Only saves space: expired keys are ignored anyway. */
@Component
public class IdempotencyKeyCleanupJob {

    private final IdempotencyKeyRepository keys;
    private final Clock clock;

    public IdempotencyKeyCleanupJob(IdempotencyKeyRepository keys, Clock clock) {
        this.keys = keys;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${app.cleanup-interval}", fixedDelayString = "${app.cleanup-interval}")
    public void deleteExpiredKeys() {
        keys.deleteAllExpired(clock.instant());
    }
}
