package com.github.joselopezz02.gateway.ratelimiter;

import org.junit.jupiter.api.Test;

import java.time.Duration;


import static org.junit.jupiter.api.Assertions.*;


/** Single-threaded behaviour: the semantics of the sliding window. */
class SlidingWindowRateLimiterTest {

    private static final Duration ONE_SECOND = Duration.ofSeconds(1);

    @Test
    void acceptsUpToLimitThenRejects() throws InterruptedException {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(3, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());
        assertTrue(limiter.tryAcquire());
        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire(), "4th event in the same window must be rejected");
    }

    @Test
    void eventExpiresExactlyOneWindowLater() throws InterruptedException {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());                  // t = 0

        clock.advanceNanos(ONE_SECOND.toNanos() - 1);      // t = 0.999999999s
        assertFalse(limiter.tryAcquire(), "1ns before expiry the event is still in the window");

        clock.advanceNanos(1);                             // t = 1.000000000s
        assertTrue(limiter.tryAcquire(), "at exactly one window the old event has expired");
    }

    @Test
    void rejectedAttemptsDoNotConsumeCapacity() throws InterruptedException {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());                  // t = 0, accepted

        clock.advance(Duration.ofMillis(600));             // t = 600ms
        assertFalse(limiter.tryAcquire());                 // rejected: must NOT be recorded

        clock.advance(Duration.ofMillis(400));             // t = 1000ms
        assertTrue(limiter.tryAcquire(),
                "only the accepted event at t=0 counts, and it has expired");
    }

    @Test
    void windowSlidesInsteadOfResettingOnFixedBoundaries() throws InterruptedException {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(2, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());                  // t = 0
        clock.advance(Duration.ofMillis(900));
        assertTrue(limiter.tryAcquire());                  // t = 900ms

        clock.advance(Duration.ofMillis(100));             // t = 1000ms: event@0 expired
        assertTrue(limiter.tryAcquire());                  // window now holds 900, 1000

        clock.advance(Duration.ofMillis(100));             // t = 1100ms
        assertFalse(limiter.tryAcquire(),
                "events at 900ms and 1000ms are both inside (100ms, 1100ms] - a fixed window would wrongly allow this");

        clock.advance(Duration.ofMillis(800));             // t = 1900ms: event@900 expired
        assertTrue(limiter.tryAcquire());
    }

    @Test
    void fullCapacityReturnsAfterLongIdlePeriod() throws InterruptedException {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new SlidingWindowRateLimiter(5, ONE_SECOND, clock);

        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.tryAcquire());
        }
        assertFalse(limiter.tryAcquire());

        clock.advance(Duration.ofMinutes(10));
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.tryAcquire(), "capacity should be fully restored, attempt " + i);
        }
        assertFalse(limiter.tryAcquire());
    }

    @Test
    void worksWhenClockStartsNegative() throws InterruptedException {
        FakeClock clock = new FakeClock(-5_000_000_000L);  // nanoTime() may legally be negative
        RateLimiter limiter = new SlidingWindowRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.advance(ONE_SECOND);
        assertTrue(limiter.tryAcquire());
    }

    @Test
    void survivesNanoTimeOverflow() throws InterruptedException {
        // Start 100ms before Long.MAX_VALUE; advancing 1.5s wraps the clock to near Long.MIN_VALUE.
        FakeClock clock = new FakeClock(Long.MAX_VALUE - Duration.ofMillis(100).toNanos());
        RateLimiter limiter = new SlidingWindowRateLimiter(1, ONE_SECOND, clock);

        assertTrue(limiter.tryAcquire());
        clock.advance(Duration.ofMillis(500));             // still before the wrap
        assertFalse(limiter.tryAcquire());

        clock.advance(Duration.ofMillis(1000));            // 1.5s elapsed, clock has wrapped
        assertTrue(limiter.tryAcquire(),
                "compare times with (now - t), never with t < now - window");
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        FakeClock clock = new FakeClock();

        assertThrows(IllegalArgumentException.class,
                () -> new SlidingWindowRateLimiter(0, ONE_SECOND, clock));
        assertThrows(IllegalArgumentException.class,
                () -> new SlidingWindowRateLimiter(-1, ONE_SECOND, clock));
        assertThrows(IllegalArgumentException.class,
                () -> new SlidingWindowRateLimiter(1, Duration.ZERO, clock));
        assertThrows(IllegalArgumentException.class,
                () -> new SlidingWindowRateLimiter(1, Duration.ofSeconds(-1), clock));
        assertThrows(NullPointerException.class,
                () -> new SlidingWindowRateLimiter(1, null, clock));
        assertThrows(NullPointerException.class,
                () -> new SlidingWindowRateLimiter(1, ONE_SECOND, null));
    }
}
