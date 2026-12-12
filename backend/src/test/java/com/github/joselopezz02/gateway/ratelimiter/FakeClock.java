package com.github.joselopezz02.gateway.ratelimiter;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Manually controlled nanosecond clock for deterministic tests. */
final class FakeClock implements LongSupplier {

    private final AtomicLong nanos;

    FakeClock() {
        this(0L);
    }

    FakeClock(long startNanos) {
        this.nanos = new AtomicLong(startNanos);
    }

    @Override
    public long getAsLong() {
        return nanos.get();
    }

    void advance(Duration d) {
        nanos.addAndGet(d.toNanos());
    }

    void advanceNanos(long n) {
        nanos.addAndGet(n);
    }
}
