package com.github.joselopezz02.gateway.ratelimiter;


import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;


public final class SlidingWindowRateLimiter implements RateLimiter {

    private final int limit;
    private final long windowNanos;
    private final LongSupplier nanoClock;
    private final Deque<Long> events = new ArrayDeque<>();

    public SlidingWindowRateLimiter(int maxEvents, Duration window) {
        this(maxEvents, window, System::nanoTime);
    }

    // check if data error must be added on system logs
    public SlidingWindowRateLimiter(int maxEvents,
                                    Duration window,
                                    LongSupplier nanoClock) {

        if (maxEvents < 1) {
            throw new IllegalArgumentException("maxEvents must be >= 1");
        }
        if (window == null) {
            throw new NullPointerException("window must not be null");
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive");
        }
        if (nanoClock == null) {
            throw new NullPointerException("nanoClock must not be null");
        }

        this.limit = maxEvents;
        this.windowNanos = window.toNanos();
        this.nanoClock = nanoClock;
    }


    @Override
    public boolean tryAcquire() {
        return tryAcquire(nanoClock.getAsLong());
    }

    /** Evict + check + record at {@code now}, as one atomic step. */
    boolean tryAcquire(long now) {
        synchronized (events) {

            while (!events.isEmpty() && now - events.peekFirst() >= windowNanos) {
                events.pollFirst();
            }

            if (events.size() < limit) {
                events.addLast(now);
                return true;
            }
            return false;
        }
    }

    /** True when no recorded event is still inside the window at {@code now}. */
    boolean isIdle(long now) {
        synchronized (events) {
            Long newest = events.peekLast();
            return newest == null || now - newest >= windowNanos;
        }
    }

}