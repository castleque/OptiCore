package com.winx.ui;

import com.winx.core.AppLog;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Bottom line: {@code NET: UP │ USER MODE │ CPU 4% │ RAM 7.1/16 GB │ READY_}.
 * Polls every N seconds on a background thread, and only while it is running:
 * the main window stops it when minimised and while a benchmark runs (SRS UI-04, FR-B11).
 * The cursor blinks only while a task is running (UI-12).
 */
public final class StatusBar extends HBox {

    private final Label net = label("NET: ..");
    private final Label mode;
    private final Label cpu = label("CPU --");
    private final Label ram = label("RAM --");
    private final Label state = label("READY_");

    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "winx-status");
        t.setDaemon(true);
        return t;
    });
    private final CompletableFuture<SystemInfo> systemInfo;
    private final Timeline blink;
    private ScheduledFuture<?> pollTask;
    private int periodSec;
    private boolean paused;
    private boolean minimized;
    private String stateText = "READY";
    private boolean cursorOn = true;

    /** The line at the bottom: network, rights, load and the state with a blinking cursor. */
    public StatusBar(CompletableFuture<SystemInfo> systemInfo, boolean admin, int periodSec) {
        this.systemInfo = systemInfo;
        this.periodSec = periodSec;
        getStyleClass().add("status-bar");
        mode = label(admin ? "ADMIN MODE" : "USER MODE");
        state.getStyleClass().add("status-state");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        getChildren().addAll(net, sep(), mode, sep(), cpu, sep(), ram, spacer, state);

        blink = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            cursorOn = !cursorOn;
            renderState();
        }));
        blink.setCycleCount(Timeline.INDEFINITE);
    }

    /** Reacts to tasks starting and finishing. Safe to call from any thread. */
    public void onTaskChanged(Optional<TaskRunner.ActiveTask> task) {
        Platform.runLater(() -> {
            if (task.isPresent()) {
                stateText = task.get().name().toUpperCase(Locale.ROOT) + " · RUNNING";
                blink.play();
                setPaused(task.get().pausesBackground());
            } else {
                stateText = "READY";
                blink.stop();
                cursorOn = true;
                setPaused(false);
            }
            renderState();
        });
    }

    public void setMinimized(boolean minimized) {
        this.minimized = minimized;
        reschedule();
    }

    public void setPeriodSec(int periodSec) {
        this.periodSec = periodSec;
        reschedule();
    }

    private void setPaused(boolean paused) {
        this.paused = paused;
        if (paused) {
            cpu.setText("CPU [PAUSED]");
        }
        reschedule();
    }

    /** Starts or stops polling depending on the current state. */
    private synchronized void reschedule() {
        if (pollTask != null) {
            pollTask.cancel(false);
            pollTask = null;
        }
        if (!minimized && !paused) {
            pollTask = poller.scheduleWithFixedDelay(this::poll, 0, periodSec, TimeUnit.SECONDS);
        }
    }

    public void start() {
        reschedule();
    }

    public void shutdown() {
        poller.shutdownNow();
        blink.stop();
    }

    /** Reads the load in the background and shows it. Nothing is drawn while the window is hidden. */
    private void poll() {
        SystemInfo si = systemInfo.getNow(null);
        if (si == null) {
            return;
        }
        try {
            SystemInfo.Live live = si.live();
            String cpuText = String.format(Locale.ROOT, "CPU %d%%", Math.round(live.cpuLoad() * 100));
            String ramText = String.format(Locale.ROOT, "RAM %.1f/%.0f GB",
                    live.ramUsedBytes() / 1073741824.0, live.ramTotalBytes() / 1073741824.0);
            String netText = live.networkUp() ? "NET: UP" : "NET: DOWN";
            Platform.runLater(() -> {
                if (paused) return;
                cpu.setText(cpuText);
                ram.setText(ramText);
                net.setText(netText);
            });
        } catch (RuntimeException e) {
            AppLog.error("Status poll failed", e);
        }
    }

    private void renderState() {
        state.setText(stateText + (cursorOn ? "_" : " "));
    }

    private static Label label(String text) {
        return new Label(text);
    }

    private static Label sep() {
        Label l = new Label("│");
        l.getStyleClass().add("status-sep");
        return l;
    }
}
