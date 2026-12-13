package com.winx.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The common queue: one job at a time, cancelling, and recovery after a failure. */
class TaskRunnerTest {

    private final TaskRunner runner = new TaskRunner();

    @AfterEach
    void tearDown() {
        runner.close();
    }

    @Test
    void returnsResult() throws Exception {
        CompletableFuture<Integer> f = runner.submit("sum", false, (l, t) -> 2 + 2, ProgressListener.NONE);
        assertEquals(4, f.get(5, TimeUnit.SECONDS));
        waitIdle();
        assertTrue(runner.current().isEmpty());
    }

    @Test
    void secondTaskIsRejectedWhileFirstRuns() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        runner.submit("first", false, (l, t) -> { release.await(); return null; }, ProgressListener.NONE);

        TaskRunner.BusyException e = assertThrows(TaskRunner.BusyException.class,
                () -> runner.submit("second", false, (l, t) -> null, ProgressListener.NONE));
        assertEquals("first", e.runningTask());
        release.countDown();
    }

    @Test
    void cancellationStopsTheJob() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Object> f = runner.submit("loop", false, (l, token) -> {
            started.countDown();
            while (true) {
                token.throwIfCancelled();
                Thread.sleep(5);
            }
        }, ProgressListener.NONE);

        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(runner.cancelCurrent());
        // a future completed with CancellationException reports itself as cancelled
        assertThrows(CancellationException.class, () -> f.get(5, TimeUnit.SECONDS));
        assertTrue(f.isCancelled());
    }

    @Test
    void failureCompletesExceptionallyAndFreesTheRunner() throws Exception {
        CompletableFuture<Object> f = runner.submit("boom", false, (l, t) -> { throw new IllegalStateException("x"); },
                ProgressListener.NONE);
        ExecutionException ex = assertThrows(ExecutionException.class, () -> f.get(5, TimeUnit.SECONDS));
        assertInstanceOf(IllegalStateException.class, ex.getCause());
        waitIdle();
        assertDoesNotThrow(() -> runner.submit("next", false, (l, t) -> null, ProgressListener.NONE).get(5, TimeUnit.SECONDS));
    }

    /** The active slot is cleared in a finally block right after the future completes. */
    private void waitIdle() throws InterruptedException {
        for (int i = 0; i < 100 && runner.current().isPresent(); i++) Thread.sleep(10);
    }

    @Test
    void nextTaskCanStartRightFromTheResult() throws Exception {
        for (int i = 0; i < 200; i++) {
            CompletableFuture<Boolean> second = new CompletableFuture<>();
            runner.submit("a", false, (l, t) -> 1, ProgressListener.NONE).whenComplete((v, e) -> {
                try {
                    runner.submit("b", false, (l, t) -> 2, ProgressListener.NONE).thenAccept(x -> second.complete(true));
                } catch (TaskRunner.BusyException ex) {
                    second.complete(false);
                }
            });
            assertTrue(second.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void closingWaitsForTheTaskToFinishItsWork() throws Exception {
        TaskRunner r = new TaskRunner();
        CountDownLatch started = new CountDownLatch(1);
        var saved = new java.util.concurrent.atomic.AtomicBoolean();
        r.submit("sort", false, (l, token) -> {
            started.countDown();
            while (!token.isCancelled()) Thread.sleep(5);
            Thread.sleep(200); // writes the journal
            saved.set(true);
            return null;
        }, ProgressListener.NONE);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        r.close();
        assertTrue(saved.get());
    }
}
