package com.vedicmeet.appserver.support;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Actual bounded executor/deadline, no mocked Future and no database/provider call. */
class SupportCheckExecutorTest {
    @Test void successfulWorkUsesAtMostFourDaemonWorkersAndCloseRejectsNewWork() {
        SupportCheckExecutor executor = new SupportCheckExecutor();
        try {
            Set<Long> threads = new HashSet<>();
            for (int i = 0; i < 20; i++) threads.add(executor.run(() -> {
                assertTrue(Thread.currentThread().isDaemon());
                return Thread.currentThread().getId();
            }));
            assertTrue(threads.size() <= 4);
        } finally { executor.close(); }
        assertThrows(RejectedExecutionException.class, () -> executor.run(() -> "must not execute"));
    }
    @Test void actualFiveSecondDeadlineCancelsBlockedWork() {
        SupportCheckExecutor executor = new SupportCheckExecutor();
        CountDownLatch release = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                long started = System.nanoTime();
                IllegalStateException result = assertThrows(IllegalStateException.class, () -> executor.run(() -> {
                    try { release.await(30, TimeUnit.SECONDS); }
                    catch (InterruptedException cancelled) { interrupted.countDown(); Thread.currentThread().interrupt(); }
                    return "late result must not become verification success";
                }));
                assertInstanceOf(TimeoutException.class, result.getCause());
                assertTrue(System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(4));
                assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            });
        } finally { release.countDown(); executor.close(); }
    }
    @Test void callerInterruptionIsPreservedAndCancelsWork() throws Exception {
        SupportCheckExecutor executor = new SupportCheckExecutor();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), exited = new CountDownLatch(1);
        AtomicBoolean preserved = new AtomicBoolean(); AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread caller = new Thread(() -> {
            try {
                executor.run(() -> { entered.countDown(); try { release.await(30, TimeUnit.SECONDS); } catch (InterruptedException cancel) { Thread.currentThread().interrupt(); } return "late"; });
                failure.set(new AssertionError("Interrupted verification must not return success"));
            } catch (IllegalStateException expected) { preserved.set(Thread.currentThread().isInterrupted()); }
            catch (Throwable unexpected) { failure.set(unexpected); }
            finally { exited.countDown(); }
        }, "test-support-check-caller");
        try {
            caller.start(); assertTrue(entered.await(2, TimeUnit.SECONDS)); caller.interrupt();
            assertTrue(exited.await(2, TimeUnit.SECONDS)); assertNull(failure.get()); assertTrue(preserved.get());
        } finally { release.countDown(); caller.interrupt(); caller.join(2000); executor.close(); }
    }
    @Test void taskExceptionIsNotReturnedAsSuccessfulDataOrExposedInPublicMessage() {
        SupportCheckExecutor executor = new SupportCheckExecutor();
        try {
            var failure = assertThrows(IllegalStateException.class, () -> executor.run(() -> { throw new IllegalArgumentException("synthetic-sensitive-details"); }));
            assertEquals("Support check unavailable", failure.getMessage()); assertInstanceOf(ExecutionException.class, failure.getCause());
        } finally { executor.close(); }
    }
}
