package com.example.ticketing.idempotency;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, UUID> {

    @Query("""
            select k from IdempotencyKey k
            where k.userId = :userId and k.endpoint = :endpoint and k.key = :key and k.expiresAt > :now""")
    Optional<IdempotencyKey> findActive(UUID userId, String endpoint, String key, Instant now);

    /** Makes room for a new record, because an expired one still blocks the unique constraint. */
    @Modifying
    @Query("""
            delete from IdempotencyKey k
            where k.userId = :userId and k.endpoint = :endpoint and k.key = :key and k.expiresAt <= :now""")
    void deleteExpired(UUID userId, String endpoint, String key, Instant now);

    @Transactional
    @Modifying
    @Query("delete from IdempotencyKey k where k.expiresAt <= :now")
    int deleteAllExpired(Instant now);
}
