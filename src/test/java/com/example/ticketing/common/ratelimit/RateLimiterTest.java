package com.example.ticketing.common.ratelimit;

import static com.example.ticketing.common.ratelimit.RateLimitPolicy.AUTHENTICATION;
import static com.example.ticketing.common.ratelimit.RateLimitPolicy.RESERVATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.example.ticketing.common.ratelimit.RateLimitProperties.Limit;
import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final RateLimitProperties PROPERTIES = new RateLimitProperties(
            new Limit(10, Duration.ofMinutes(1)), new Limit(2, Duration.ofMinutes(1)));

    private final Clock clock = mock(Clock.class);
    private final RateLimiter rateLimiter = new RateLimiter(PROPERTIES, clock);

    @BeforeEach
    void startClock() {
        given(clock.instant()).willReturn(NOW);
    }

    @Test
    void rejectsRequestsBeyondTheLimit() {
        consume(AUTHENTICATION, "a", 10);

        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> rateLimiter.consume(AUTHENTICATION, "a"))
                .returns(6L, RateLimitExceededException::getRetryAfterSeconds);
    }

    @Test
    void theAnnouncedWaitingTimeIsLongEnough() {
        consume(AUTHENTICATION, "a", 10);
        given(clock.instant()).willReturn(NOW.plusMillis(1500));

        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> rateLimiter.consume(AUTHENTICATION, "a"))
                .returns(5L, RateLimitExceededException::getRetryAfterSeconds);

        given(clock.instant()).willReturn(NOW.plusMillis(6500));
        rateLimiter.consume(AUTHENTICATION, "a");
    }

    @Test
    void neverGrantsMoreThanTheLimitAtOnce() {
        consume(AUTHENTICATION, "a", 10);
        given(clock.instant()).willReturn(NOW.plus(Duration.ofDays(1)));
        consume(AUTHENTICATION, "a", 10);

        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> rateLimiter.consume(AUTHENTICATION, "a"));
    }

    /** Unused buckets are deleted. If that happened too early, waiting a little would restore the whole allowance. */
    @Test
    void doesNotForgetClientsBeforeTheirPeriodIsOver() {
        RateLimiter hourly = new RateLimiter(
                new RateLimitProperties(new Limit(2, Duration.ofHours(1)), new Limit(2, Duration.ofMinutes(1))),
                clock);
        hourly.consume(AUTHENTICATION, "a");
        hourly.consume(AUTHENTICATION, "a");

        given(clock.instant()).willReturn(NOW.plus(Duration.ofMinutes(31)));
        hourly.consume(AUTHENTICATION, "a");

        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> hourly.consume(AUTHENTICATION, "a"));
    }

    @Test
    void clientsAndPoliciesDoNotAffectEachOther() {
        consume(RESERVATION, "a", 2);
        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> rateLimiter.consume(RESERVATION, "a"));

        rateLimiter.consume(RESERVATION, "b");
        rateLimiter.consume(AUTHENTICATION, "a");
    }

    @Test
    void simultaneousRequestsCannotExceedTheLimit() throws InterruptedException {
        List<Outcome<Boolean>> outcomes = Concurrently.run(50, () -> {
            rateLimiter.consume(AUTHENTICATION, "a");
            return true;
        });

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(10);
    }

    private void consume(RateLimitPolicy policy, String client, int times) {
        for (int i = 0; i < times; i++) {
            rateLimiter.consume(policy, client);
        }
    }
}
