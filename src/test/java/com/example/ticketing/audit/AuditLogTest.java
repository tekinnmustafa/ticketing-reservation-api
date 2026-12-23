package com.example.ticketing.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuditLogTest {

    @Test
    void truncatesAnOversizedUserAgent() {
        assertThat(withUserAgent("x".repeat(10_000)).getUserAgent()).hasSize(AuditLog.USER_AGENT_MAX_LENGTH);
    }

    @Test
    void acceptsAMissingUserAgent() {
        assertThat(withUserAgent(null).getUserAgent()).isNull();
    }

    private static AuditLog withUserAgent(String userAgent) {
        return new AuditLog(
                null, AuditAction.LOGIN_FAILED, AuditResourceType.USER, null, "127.0.0.1", userAgent, Instant.EPOCH);
    }
}
