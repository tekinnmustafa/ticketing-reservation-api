package com.example.ticketing.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.example.ticketing.support.Concurrently.Outcome;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The other concurrency tests rely on this class, and a mistake here could make them wait forever. */
@Timeout(10)
class ConcurrentlyTest {

    @Test
    void returnsResultsAndFailuresInTheOrderOfTheActions() throws InterruptedException {
        IllegalStateException failure = new IllegalStateException("expected");

        List<Outcome<String>> outcomes = Concurrently.run(List.of(() -> "first", () -> {
            throw failure;
        }));

        assertThat(outcomes).containsExactly(new Outcome<>("first", null), new Outcome<>(null, failure));
    }

    @Test
    void stopsActionsThatDoNotFinishInTime() throws InterruptedException {
        CountDownLatch never = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        List<Callable<Object>> actions = List.of(() -> {
            try {
                never.await();
            } catch (InterruptedException exception) {
                interrupted.countDown();
            }
            return null;
        });

        assertThatIllegalStateException().isThrownBy(() -> Concurrently.run(actions, Duration.ofMillis(100)));

        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
    }
}
