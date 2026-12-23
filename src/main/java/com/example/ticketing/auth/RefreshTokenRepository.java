package com.example.ticketing.auth;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /**
     * Checks and revokes in one statement. Of several concurrent calls for the same token, the database lets exactly
     * one succeed; reading the token first and updating it afterwards would let all of them through.
     *
     * @return 1 if the token was still active, otherwise 0
     */
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.id = :id and t.revokedAt is null")
    int revokeIfActive(UUID id, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeFamily(UUID familyId, Instant now);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt <= :now")
    int deleteAllExpired(Instant now);
}
