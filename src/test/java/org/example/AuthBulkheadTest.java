package org.example;

import org.example.platform.security.AuthBulkhead;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AuthBulkheadTest {
    @Test
    void rejectsWhenConcurrentAndWaitingCapacityAreFull() throws Exception {
        var bulkhead = new AuthBulkhead(true, 1, 1, 5_000, 1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(3);
        try {
            var first = executor.submit(() -> bulkhead.execute(() -> {
                entered.countDown();
                await(release);
                return "done";
            }));
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            var secondResult = new java.util.concurrent.atomic.AtomicReference<String>();
            var second = new Thread(() -> secondResult.set(bulkhead.execute(() -> "queued")));
            second.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            while (second.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) Thread.onSpinWait();
            assertEquals(Thread.State.TIMED_WAITING, second.getState());
            assertThrows(AuthBulkhead.OverloadedException.class,
                    () -> bulkhead.execute(() -> "rejected"));
            release.countDown();
            assertEquals("done", first.get(1, TimeUnit.SECONDS));
            second.join(1_000);
            assertFalse(second.isAlive());
            assertEquals("queued", secondResult.get());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void timesOutAndReleasesPermitWhenActionThrows() throws Exception {
        var bulkhead = new AuthBulkhead(true, 1, 1, 20, 1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var first = executor.submit(() -> bulkhead.execute(() -> {
                entered.countDown();
                await(release);
                throw new IllegalStateException("failure");
            }));
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            assertThrows(AuthBulkhead.OverloadedException.class, () -> bulkhead.execute(() -> "timeout"));
            release.countDown();
            assertThrows(ExecutionException.class, () -> first.get(1, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, () -> bulkhead.execute(() -> { throw new IllegalStateException(); }));
            assertEquals("permit returned", bulkhead.execute(() -> "permit returned"));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void disabledModeBypassesLimits() {
        var bulkhead = new AuthBulkhead(false, 1, 0, 0, 1);
        var calls = new AtomicInteger();
        assertEquals(1, bulkhead.execute(calls::incrementAndGet));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("test latch timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
