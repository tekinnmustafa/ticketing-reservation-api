package com.example.ticketing.common.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Gives every client a token bucket per policy. The buckets live in the memory of this instance, so several instances
 * would each grant the full allowance; Bucket4j can keep them in Redis or PostgreSQL instead.
 */
@Component
public final class RateLimiter {

    /** Keeps memory bounded even if somebody sends requests from countless addresses. */
    private static final int MAX_BUCKETS = 100_000;

    private final RateLimitProperties properties;
    private final TimeMeter timeMeter;
    private final Cache<BucketKey, Bucket> buckets;

    public RateLimiter(RateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.timeMeter = new ClockTimeMeter(clock);
        this.buckets = Caffeine.newBuilder()
                .ticker(timeMeter::currentTimeNanos)
                .maximumSize(MAX_BUCKETS)
                // A bucket nobody used for a whole period is full again, so forgetting it changes nothing
                .expireAfterAccess(properties.longestPeriod())
                .build();
    }

    /** @throws RateLimitExceededException if the client has used up its allowance */
    public void consume(RateLimitPolicy policy, String client) {
        Bucket bucket = buckets.get(new BucketKey(policy, client), key -> newBucket(key.policy()));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            throw new RateLimitExceededException(Duration.ofNanos(probe.getNanosToWaitForRefill()));
        }
    }

    private Bucket newBucket(RateLimitPolicy policy) {
        RateLimitProperties.Limit limit = properties.limitFor(policy);
        return Bucket.builder()
                .addLimit(bandwidth -> bandwidth
                        .capacity(limit.requests())
                        .refillGreedy(limit.requests(), limit.period()))
                .withCustomTimePrecision(timeMeter)
                .build();
    }

    private record BucketKey(RateLimitPolicy policy, String client) {}

    private record ClockTimeMeter(Clock clock) implements TimeMeter {

        @Override
        public long currentTimeNanos() {
            Instant now = clock.instant();
            return TimeUnit.SECONDS.toNanos(now.getEpochSecond()) + now.getNano();
        }

        @Override
        public boolean isWallClockBased() {
            return true;
        }
    }
}
