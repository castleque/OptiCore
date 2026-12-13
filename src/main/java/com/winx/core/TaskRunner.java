package com.winx.core;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * Single entry point for long operations (disk, network, benchmarks).
 * <ul>
 *   <li>Only one heavy task runs at a time: a second {@link #submit} throws {@link BusyException}.</li>
 *   <li>Every task can be cancelled through its {@link CancellationToken}.</li>
 *   <li>Errors never escape: the returned future completes exceptionally and the error is logged.</li>
 * </ul>
 */
public final class TaskRunner implements AutoCloseable {

    private static final long STOP_WAIT_MS = 6000;

    /** A unit of work. It must check the token regularly and report through the listener. */
    @FunctionalInterface
    public interface Job<T> {
        T run(ProgressListener listener, CancellationToken token) throws Exception;
    }

    /** What is running right now. */
    public record ActiveTask(String name, boolean pausesBackground, CancellationToken token) {}

    /** Thrown when a heavy task is already running. */
    public static final class BusyException extends Exception {
        private final String runningTask;

        public BusyException(String runningTask) {
            super(tr("Дождитесь завершения: {0}", runningTask));
            this.runningTask = runningTask;
        }

        public String runningTask() {
            return runningTask;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "winx-task");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<ActiveTask> active = new AtomicReference<>();
    private final List<Consumer<Optional<ActiveTask>>> listeners = new CopyOnWriteArrayList<>();

    /**
     * Starts {@code job} in the background.
     *
     * @param pausesBackground if true, status bar polling and other background refreshes
     *                         pause while it runs (used by the benchmark)
     */
    public <T> CompletableFuture<T> submit(String name, boolean pausesBackground,
                                           Job<T> job, ProgressListener listener) throws BusyException {
        CancellationToken token = new CancellationToken();
        ActiveTask task = new ActiveTask(name, pausesBackground, token);
        ActiveTask other = active.compareAndExchange(null, task);
        if (other != null) throw new BusyException(other.name());
        notifyListeners();

        CompletableFuture<T> future = new CompletableFuture<>();
        executor.execute(() -> {
            T result = null;
            Throwable error = null;
            try {
                result = job.run(listener, token);
            } catch (Throwable t) {
                if (!(t instanceof java.util.concurrent.CancellationException)) {
                    AppLog.error("Task failed: " + name, t);
                }
                error = t;
            }
            // free first: whoever waits for the result may start the next task at once
            active.set(null);
            try {
                notifyListeners();
            } finally {
                if (error == null) future.complete(result);
                else future.completeExceptionally(error);
            }
        });
        return future;
    }

    public Optional<ActiveTask> current() {
        return Optional.ofNullable(active.get());
    }

    /** Requests cancellation of the running task. Returns false if nothing is running. */
    public boolean cancelCurrent() {
        ActiveTask task = active.get();
        if (task == null) {
            return false;
        }
        task.token().cancel();
        return true;
    }

    /** Called on the task thread whenever a task starts or finishes. */
    public void addListener(Consumer<Optional<ActiveTask>> listener) {
        listeners.add(listener);
    }

    private void notifyListeners() {
        Optional<ActiveTask> now = current();
        listeners.forEach(l -> l.accept(now));
    }

    /**
     * Asks the running task to stop and waits for it: a sorting has to write its journal, a cleaning has to
     * start the Windows services again. A task that does not listen is interrupted.
     */
    @Override
    public void close() {
        cancelCurrent();
        executor.shutdown();
        try {
            if (executor.awaitTermination(STOP_WAIT_MS, TimeUnit.MILLISECONDS)) return;
            executor.shutdownNow();
            if (!executor.awaitTermination(STOP_WAIT_MS, TimeUnit.MILLISECONDS)) AppLog.warn("A task did not stop in time");
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
