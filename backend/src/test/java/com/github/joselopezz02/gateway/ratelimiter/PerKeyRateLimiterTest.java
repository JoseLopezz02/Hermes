package com.github.joselopezz02.gateway.ratelimiter;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/** Single-threaded behaviour: per-key isolation and memory hygiene. */
class PerKeyRateLimiterTest {

    private static final Duration ONE_SECOND = Duration.ofSeconds(1);

    @Test
    void keysAreIndependent() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(2, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire("merchant-A"));
        assertTrue(limiter.tryAcquire("merchant-A"));
        assertFalse(limiter.tryAcquire("merchant-A"));

        assertTrue(limiter.tryAcquire("merchant-B"), "B must not be affected by A's traffic");
        assertTrue(limiter.tryAcquire("merchant-B"));
        assertFalse(limiter.tryAcquire("merchant-B"));
    }

    @Test
    void windowSlidesIndependentlyPerKey() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire("A"));                  // t = 0
        clock.advance(Duration.ofMillis(600));
        assertTrue(limiter.tryAcquire("B"));                  // t = 600ms

        clock.advance(Duration.ofMillis(400));                // t = 1000ms
        assertTrue(limiter.tryAcquire("A"), "A's event expired");
        assertFalse(limiter.tryAcquire("B"), "B's event has not expired yet");
    }

    @Test
    void trackedKeysReflectsSeenKeys() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(5, ONE_SECOND, clock);

        limiter.tryAcquire("A");
        limiter.tryAcquire("B");
        limiter.tryAcquire("A");
        assertEquals(2, limiter.trackedKeys(), "two distinct keys seen");
    }

    @Test
    void evictIdleKeepsLiveKeysAndDropsExpiredOnes() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(3, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire("old"));                // t = 0
        clock.advance(Duration.ofMillis(500));
        assertTrue(limiter.tryAcquire("fresh"));              // t = 500ms

        limiter.evictIdle();
        assertEquals(2, limiter.trackedKeys(), "nothing has expired yet");

        clock.advance(Duration.ofMillis(600));                // t = 1100ms: "old" expired, "fresh" alive
        limiter.evictIdle();
        assertEquals(1, limiter.trackedKeys(), "only the idle key may be dropped");
    }

    @Test
    void evictionNeverGrantsExtraCapacity() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire("A"));
        limiter.evictIdle();                                  // A is live: must survive
        assertFalse(limiter.tryAcquire("A"), "evicting a live key would reset its window");

        clock.advance(ONE_SECOND);
        limiter.evictIdle();
        assertTrue(limiter.tryAcquire("A"));
    }

    @Test
    void memoryIsReclaimedAfterKeysGoQuiet() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(1, ONE_SECOND, clock);

        for (int i = 0; i < 10_000; i++) {
            assertTrue(limiter.tryAcquire("card-" + i));
        }
        assertEquals(10_000, limiter.trackedKeys());

        clock.advance(Duration.ofMinutes(1));
        limiter.evictIdle();
        assertEquals(0, limiter.trackedKeys(), "all keys idle: map must be empty again");
    }

    @Test
    void rejectsNullKeyAndInvalidArguments() {
        FakeClock clock = new FakeClock();
        PerKeyRateLimiter limiter = new PerKeyRateLimiter(1, ONE_SECOND, clock);

        assertThrows(NullPointerException.class, () -> limiter.tryAcquire(null));
        assertThrows(IllegalArgumentException.class,
                () -> new PerKeyRateLimiter(0, ONE_SECOND, clock));
        assertThrows(IllegalArgumentException.class,
                () -> new PerKeyRateLimiter(1, Duration.ZERO, clock));
        assertThrows(NullPointerException.class,
                () -> new PerKeyRateLimiter(1, ONE_SECOND, null));
    }
}
