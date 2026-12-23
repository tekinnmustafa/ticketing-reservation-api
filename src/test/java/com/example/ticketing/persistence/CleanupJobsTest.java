package com.example.ticketing.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ticketing.auth.RefreshToken;
import com.example.ticketing.auth.RefreshTokenCleanupJob;
import com.example.ticketing.auth.RefreshTokenRepository;
import com.example.ticketing.idempotency.IdempotencyKey;
import com.example.ticketing.idempotency.IdempotencyKeyCleanupJob;
import com.example.ticketing.idempotency.IdempotencyKeyRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.user.Role;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class CleanupJobsTest {

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private IdempotencyKeyRepository keys;

    @Autowired
    private IdempotencyKeyCleanupJob keyCleanupJob;

    @Autowired
    private RefreshTokenRepository refreshTokens;

    @Autowired
    private RefreshTokenCleanupJob tokenCleanupJob;

    private UUID userId;

    @BeforeEach
    void createUser() {
        userId = testUsers.create(Role.CUSTOMER).id();
    }

    @Test
    void deletesOnlyExpiredIdempotencyKeys() {
        UUID expired = saveKey(Duration.ofHours(25));
        UUID active = saveKey(Duration.ofHours(23));

        keyCleanupJob.deleteExpiredKeys();

        assertThat(keys.existsById(expired)).isFalse();
        assertThat(keys.existsById(active)).isTrue();
    }

    @Test
    void deletesOnlyExpiredRefreshTokens() {
        UUID expired = saveToken(Duration.ofDays(8));
        UUID active = saveToken(Duration.ofDays(6));

        tokenCleanupJob.deleteExpiredTokens();

        assertThat(refreshTokens.existsById(expired)).isFalse();
        assertThat(refreshTokens.existsById(active)).isTrue();
    }

    private UUID saveKey(Duration age) {
        Instant createdAt = Instant.now().minus(age);
        String key = UUID.randomUUID().toString();
        return keys.save(new IdempotencyKey(
                        userId, key, "POST /test", "0".repeat(64), createdAt, Duration.ofDays(1)))
                .getId();
    }

    private UUID saveToken(Duration age) {
        Instant createdAt = Instant.now().minus(age);
        return refreshTokens
                .save(new RefreshToken(userId, UUID.randomUUID(), createdAt, createdAt.plus(Duration.ofDays(7))))
                .getId();
    }
}
