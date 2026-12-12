package com.github.joselopezz02.gateway.ratelimiter;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Multi-threaded behaviour: per-key atomicity, and eviction racing with traffic. */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class PerKeyRateLimiterConcurrencyTest {

    private static final int THREADS = 64;
    private static final int KEYS = 8;
    private static final int ATTEMPTS_PER_THREAD_PER_KEY = 4;
    private static final int LIMIT = 20;
    private static final Duration WINDOW = Duration.ofSeconds(1);

    private static ExecutorService pool;

    @BeforeAll
    static void startPool() {
        pool = Executors.newFixedThreadPool(THREADS);
    }

    @AfterAll
    static void stopPool() {
        pool.shutdownNow();
    }

    @RepeatedTest(200)
    void firstTouchOfANewKeyCreatesExactlyOneWindow() throws Exception {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(1, WINDOW, clock);

        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < THREADS; i++) {
            results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return limiter.tryAcquire("brand-new-key") ? 1 : 0;
            }));
        }
        ready.await();
        start.countDown();

        int accepted = 0;
        for (Future<Integer> f : results) {
            accepted += f.get();
        }
        assertEquals(1, accepted,
                "threads racing on a new key must share one window, not create several");
    }

    @RepeatedTest(100)
    void eachKeyEnforcesItsOwnLimitUnderContention() throws Exception {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(LIMIT, WINDOW, clock);

        AtomicIntegerArray accepted = new AtomicIntegerArray(KEYS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();

        for (int i = 0; i < THREADS; i++) {
            results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                for (int a = 0; a < ATTEMPTS_PER_THREAD_PER_KEY; a++) {
                    for (int k = 0; k < KEYS; k++) {
                        if (limiter.tryAcquire("key-" + k)) {
                            accepted.incrementAndGet(k);
                        }
                    }
                }
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> f : results) {
            f.get();
        }

        for (int k = 0; k < KEYS; k++) {
            assertEquals(LIMIT, accepted.get(k), "key-" + k);
        }
    }

    @RepeatedTest(100)
    void concurrentEvictionDoesNotDisturbLiveTraffic() throws Exception {
        FakeClock clock = new FakeClock();   // frozen: no key ever becomes idle mid-burst
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(LIMIT, WINDOW, clock);

        AtomicBoolean sweeping = new AtomicBoolean(true);
        Future<?> sweeper = pool.submit(() -> {
            while (sweeping.get()) {
                limiter.evictIdle();
            }
            return null;
        });

        CountDownLatch ready = new CountDownLatch(THREADS - 1);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < THREADS - 1; i++) {
            results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                int ok = 0;
                for (int a = 0; a < ATTEMPTS_PER_THREAD_PER_KEY; a++) {
                    if (limiter.tryAcquire("hot-key")) {
                        ok++;
                    }
                }
                return ok;
            }));
        }
        ready.await();
        start.countDown();

        int accepted = 0;
        for (Future<Integer> f : results) {
            accepted += f.get();
        }
        sweeping.set(false);
        sweeper.get();

        assertEquals(LIMIT, accepted,
                "a sweeper running concurrently must not drop a live key or lose events");
    }
}
