package com.github.joselopezz02.gateway.ratelimiter;



import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;


public final class PerKeyRateLimiter implements KeyedRateLimiter {

    private final ConcurrentHashMap<String, SlidingWindowRateLimiter> map = new ConcurrentHashMap<>();
    private final int maxEvents;
    private final Duration window;
    private final LongSupplier nanoClock;

    public PerKeyRateLimiter(int maxEvents, Duration window) {
        this(maxEvents, window, System::nanoTime);
    }

    // check if data error must be added on system logs
    public PerKeyRateLimiter(int maxEvents,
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

        this.maxEvents = maxEvents;
        this.window = window;
        this.nanoClock = nanoClock;
    }

    @Override
    public boolean tryAcquire(String key) {

        // compute() runs atomically per key, so evictIdle() cannot remove this window between
        // "find or create it" and "record into it". The clock is read inside for the same reason:
        // a timestamp taken before waiting for the key could be older than an eviction decision.
        boolean[] accepted = new boolean[1];
        map.compute(key, (k, w) -> {
            if (w == null) {
                w = new SlidingWindowRateLimiter(maxEvents, window, nanoClock);
            }
            accepted[0] = w.tryAcquire(nanoClock.getAsLong());
            return w;
        });

        return accepted[0];
    }

    /**
     * Drops every key whose window currently holds no events.
     * Called by a background sweeper in production (pending to implement the job!!!!); called directly by tests.
     */
    public void evictIdle() {

        long now = nanoClock.getAsLong();
        for (String key : map.keySet()) {
            // Atomic per key, like compute() in tryAcquire: no event can land between the
            // idle check and the removal. Returning null removes the entry.
            map.computeIfPresent(key, (k, w) -> w.isIdle(now) ? null : w);
        }
    }


    public int trackedKeys() {
        return map.size();
    }
}
