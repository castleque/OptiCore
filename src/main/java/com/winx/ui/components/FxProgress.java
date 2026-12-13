package com.winx.ui.components;

import com.winx.core.ProgressListener;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Bridges {@link ProgressListener} (called from a worker thread) to the UI.
 * Progress is coalesced to at most {@value #MAX_UPDATES_PER_SECOND} UI updates per
 * second; log lines are never dropped, only batched.
 */
public final class FxProgress implements ProgressListener {

    private static final int MAX_UPDATES_PER_SECOND = 10;
    private static final long MIN_INTERVAL_NS = 1_000_000_000L / MAX_UPDATES_PER_SECOND;
    private static final ScheduledExecutorService DELAY = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "winx-progress");
        t.setDaemon(true);
        return t;
    });

    private final BiConsumer<Double, String> onProgress;
    private final Consumer<List<ConsoleView.Line>> onLines;

    private final Object lock = new Object();
    private double fraction;
    private String step;
    private List<ConsoleView.Line> pendingLines = new ArrayList<>();
    private boolean scheduled;
    private long lastFlush;

    public FxProgress(BiConsumer<Double, String> onProgress, Consumer<List<ConsoleView.Line>> onLines) {
        this.onProgress = onProgress;
        this.onLines = onLines;
    }

    @Override
    public void progress(double fraction, String step) {
        synchronized (lock) {
            this.fraction = fraction;
            this.step = step;
        }
        schedule(false);
    }

    @Override
    public void log(Level level, String message) {
        synchronized (lock) {
            pendingLines.add(ConsoleView.line(level, message));
        }
        schedule(false);
    }

    /** Pushes whatever is pending right away (call when the task ends). */
    public void flush() {
        schedule(true);
    }

    /** Asks for a redraw, but not more often than the limit: a fast job would freeze the window otherwise. */
    private void schedule(boolean force) {
        synchronized (lock) {
            if (scheduled) return;
            long now = System.nanoTime();
            if (!force && now - lastFlush < MIN_INTERVAL_NS) {
                scheduled = true;
                long delayMs = Math.max(1, (MIN_INTERVAL_NS - (now - lastFlush)) / 1_000_000);
                DELAY.schedule(() -> Platform.runLater(this::apply), delayMs, TimeUnit.MILLISECONDS);
                return;
            }
            scheduled = true;
        }
        Platform.runLater(this::apply);
    }

    /** Takes everything gathered since the last time and shows it in one go. */
    private void apply() {
        double f;
        String s;
        List<ConsoleView.Line> lines;
        synchronized (lock) {
            f = fraction;
            s = step;
            lines = pendingLines;
            pendingLines = new ArrayList<>();
            scheduled = false;
            lastFlush = System.nanoTime();
        }
        onProgress.accept(f, s);
        if (!lines.isEmpty()) {
            onLines.accept(lines);
        }
    }
}
