package com.example.ticketing.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Runs actions on separate threads that all start at the same moment. */
public final class Concurrently {

    private static final int TIMEOUT_SECONDS = 30;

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
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(actions.size())) {
            for (Callable<T> action : actions) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return action.call();
                }));
            }
            if (!ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Threads did not start in time");
            }
            start.countDown();
        }
        List<Outcome<T>> outcomes = new ArrayList<>();
        for (Future<T> future : futures) {
            outcomes.add(outcomeOf(future));
        }
        return outcomes;
    }

    private static <T> Outcome<T> outcomeOf(Future<T> future) throws InterruptedException {
        try {
            return new Outcome<>(future.get(), null);
        } catch (ExecutionException exception) {
            return new Outcome<>(null, exception.getCause());
        }
    }
}
