package com.example.ticketing.support;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Runs actions on separate threads that all start at the same moment. */
public final class Concurrently {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private Concurrently() {}

    /** The outcome of one call: exactly one of the two values is set. */
    public record Outcome<T>(T result, Throwable failure) {

        public boolean succeeded() {
            return failure == null;
        }
    }

    public static <T> List<Outcome<T>> run(int threads, Callable<T> action) throws InterruptedException {
        return run(Collections.nCopies(threads, action));
    }

    /** Runs each action on its own thread and returns the outcomes in the same order. */
    public static <T> List<Outcome<T>> run(List<Callable<T>> actions) throws InterruptedException {
        return run(actions, TIMEOUT);
    }

    /** Fails instead of waiting forever if a thread gets stuck. */
    static <T> List<Outcome<T>> run(List<Callable<T>> actions, Duration timeout) throws InterruptedException {
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(actions.size());
        try {
            for (Callable<T> action : actions) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return action.call();
                }));
            }
            if (!ready.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Threads did not start in time");
            }
            start.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Threads did not finish in time");
            }
            return futures.stream().map(Concurrently::outcomeOf).toList();
        } finally {
            executor.shutdownNow(); // Interrupts threads that are still waiting
        }
    }

    private static <T> Outcome<T> outcomeOf(Future<T> finished) {
        return finished.state() == Future.State.SUCCESS
                ? new Outcome<>(finished.resultNow(), null)
                : new Outcome<>(null, finished.exceptionNow());
    }
}
