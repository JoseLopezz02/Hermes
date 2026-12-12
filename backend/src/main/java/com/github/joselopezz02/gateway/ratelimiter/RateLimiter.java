package com.github.joselopezz02.gateway.ratelimiter;

/**
 * Admits or rejects events so that no more than a fixed number of events
 * are accepted within any rolling time window.
 */
public interface RateLimiter {

    /**
     * Atomically decides whether one more event fits in the current window.
     *
     * <p>If it fits, the event is recorded at the current clock time and
     * {@code true} is returned. If it does not fit, nothing is recorded and
     * {@code false} is returned. This method never blocks waiting for capacity.
     *
     * @return {@code true} if the event was accepted, {@code false} if rejected
     */
    boolean tryAcquire() throws InterruptedException;
}

