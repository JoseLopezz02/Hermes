package com.github.joselopezz02.gateway.ratelimiter;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Multi-threaded behaviour. Races are probabilistic, so each scenario is
 * repeated many times. A broken implementation will usually fail within a
 * few repetitions; a correct one must pass all of them.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class SlidingWindowRateLimiterConcurrencyTest {

    private static final int THREADS = 64;
    private static final int ATTEMPTS_PER_THREAD = 8;   // 512 attempts per burst
    private static final int LIMIT = 50;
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

    @RepeatedTest(300)
    void exactlyLimitEventsAcceptedWhenAllThreadsFireAtOnce() throws Exception {
        FakeClock clock = new FakeClock();                  // frozen: everything is in one window
        RateLimiter limiter = new SlidingWindowRateLimiter(LIMIT, WINDOW, clock);

        int accepted = burst(limiter);

        assertEquals(LIMIT, accepted,
                "more than LIMIT means a check-then-act race; fewer means lost capacity");
    }

    @RepeatedTest(100)
    void limitIsEnforcedAgainInEveryNewWindowUnderContention() throws Exception {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(LIMIT, WINDOW, clock);

        for (int round = 0; round < 5; round++) {
            int accepted = burst(limiter);
            assertEquals(LIMIT, accepted, "round " + round);
            clock.advance(WINDOW);                          // all previous events expire
        }
    }

    /**
     * Releases THREADS threads at the same instant; each calls tryAcquire
     * ATTEMPTS_PER_THREAD times. Returns the total number of accepted events.
     */
    private static int burst(RateLimiter limiter) throws Exception {
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>(THREADS);

        for (int i = 0; i < THREADS; i++) {
            results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                int ok = 0;
                for (int a = 0; a < ATTEMPTS_PER_THREAD; a++) {
                    if (limiter.tryAcquire()) {
                        ok++;
                    }
                }
                return ok;
            }));
        }

        ready.await();       // every worker is parked on the start gate
        start.countDown();   // release them all together

        int total = 0;
        for (Future<Integer> f : results) {
            total += f.get();
        }
        return total;
    }
}
