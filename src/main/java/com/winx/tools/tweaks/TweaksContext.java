package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.tweaks.logic.AdminScript;
import com.winx.tools.tweaks.logic.Registry;
import com.winx.tools.tweaks.logic.TweakBackup;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.tools.tweaks.logic.UndoStore;
import com.winx.tools.tweaks.logic.WinRegistry;
import com.winx.tools.tweaks.logic.Windows;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.scene.Node;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.winx.core.L.tr;

/** What every pane of «Оптимизации» shares: the registry, the engine, the admin script, background work. */
final class TweaksContext {

    final AppContext app;
    final Registry reg;
    final TweakBackup backup;
    final AdminScript admin = new AdminScript(15 * 60_000L); // .NET 3.5 downloads take minutes
    final TweakEngine engine;
    final UndoStore undo;
    final int build;

    private final ExecutorService readers = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "tweaks-read");
        t.setDaemon(true);
        return t;
    });

    TweaksContext(AppContext app) {
        this(app, new WinRegistry());
    }

    /** @param reg null on Linux: there is no registry */
    TweaksContext(AppContext app, Registry reg) {
        this.app = app;
        this.reg = reg;
        this.backup = new TweakBackup(app.paths().dataDir().resolve("tweaks-backup.json"));
        this.engine = new TweakEngine(reg, backup, app.admin(), admin);
        this.undo = new UndoStore(app.paths().dataDir().resolve("changes-backup.json"));
        this.build = reg == null ? 0 : Windows.build(reg);
    }

    /** Reads something slow (PowerShell, powercfg) off the UI thread, then shows it. */
    <T> void load(Supplier<T> read, Consumer<T> show) {
        CompletableFuture.supplyAsync(read, readers).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) AppLog.error("Tweaks read failed", e);
            show.accept(e == null ? v : null);
        }));
    }

    /**
     * Changes something through the task runner (one change at a time in the whole app).
     * {@code done} gets the result, or null and an error on failure.
     */
    <T> void change(Node owner, String name, TaskRunner.Job<T> job, java.util.function.BiConsumer<T, Throwable> done) {
        CompletableFuture<T> f;
        try {
            f = app.taskRunner().submit(name, false, job, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(owner.getScene().getWindow(), tr("Подождите"), e.getMessage());
            done.accept(null, e);
            return;
        }
        f.whenComplete((v, e) -> Platform.runLater(() -> {
            Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
            if (cause != null) AppLog.error(name + " failed", cause);
            done.accept(v, cause);
        }));
    }

    void log(String message) {
        app.actionLog().append("tweaks", message);
    }
}
