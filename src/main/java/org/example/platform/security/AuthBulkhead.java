package org.example.platform.security;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Bounds concurrent authentication work and the number of request threads waiting for it. */
public final class AuthBulkhead {
    public static final class OverloadedException extends RuntimeException {
        private final long retryAfterSeconds;

        public OverloadedException(long retryAfterSeconds) {
            super("AUTH_OVERLOADED");
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    private final boolean enabled;
    private final Semaphore permits;
    private final AtomicInteger waiting = new AtomicInteger();
    private final int maxWaiting;
    private final long maxWaitMs;
    private final long retryAfterSeconds;

    public AuthBulkhead(boolean enabled, int maxConcurrent, int maxWaiting, long maxWaitMs,
                        long retryAfterSeconds) {
        if (maxConcurrent <= 0 || maxWaiting < 0 || maxWaitMs < 0 || retryAfterSeconds <= 0) {
            throw new IllegalArgumentException("Auth bulkhead settings are out of range");
        }
        this.enabled = enabled;
        this.permits = new Semaphore(maxConcurrent, true);
        this.maxWaiting = maxWaiting;
        this.maxWaitMs = maxWaitMs;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public <T> T execute(Supplier<T> action) {
        if (!enabled) return action.get();

        boolean acquired = false;
        boolean queued = false;
        try {
            acquired = permits.tryAcquire(0, TimeUnit.MILLISECONDS);
            if (!acquired) {
                synchronized (waiting) {
                    if (waiting.get() >= maxWaiting) throw overloaded();
                    waiting.incrementAndGet();
                    queued = true;
                }
                try {
                    acquired = permits.tryAcquire(maxWaitMs, TimeUnit.MILLISECONDS);
                } finally {
                    waiting.decrementAndGet();
                    queued = false;
                }
                if (!acquired) throw overloaded();
            }
            return action.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw overloaded();
        } finally {
            if (queued) waiting.decrementAndGet();
            if (acquired) permits.release();
        }
    }

    private OverloadedException overloaded() {
        return new OverloadedException(retryAfterSeconds);
    }
}
