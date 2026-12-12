package com.github.joselopezz02.gateway.ratelimiter;

public interface KeyedRateLimiter {

    /**
     * Atomically decides whether one more event fits in {@code key}'s current window.
     *
     * @param key the bucket this event belongs to; never {@code null}
     * @return {@code true} if accepted and recorded, {@code false} if rejected
     */
    boolean tryAcquire(String key);
}
