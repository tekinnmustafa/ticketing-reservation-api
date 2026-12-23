package com.example.ticketing.common.ratelimit;

import java.time.Duration;

public final class RateLimitExceededException extends RuntimeException {

    private final Duration retryAfter;

    public RateLimitExceededException(Duration retryAfter) {
        super("Too many requests");
        this.retryAfter = retryAfter;
    }

    /** Rounded up, because a client that comes back a moment too early is rejected again. */
    public long getRetryAfterSeconds() {
        return retryAfter.plusSeconds(1).minusNanos(1).toSeconds();
    }
}
