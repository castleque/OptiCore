package com.winx.tools.vault;

import com.winx.core.AppLog;
import javafx.application.Platform;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * «Сейф» while OptiCore runs: lives as long as the clipboard tool, so it stays open when the user
 * looks at another tool, and locks itself after a while without the user.
 */
public final class VaultSession {

    private final Vault vault;
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vault");
        t.setDaemon(true);
        return t;
    });
    private volatile long lastTouch = System.currentTimeMillis();

    public VaultSession(Path file) {
        vault = new Vault(file);
    }

    public Vault vault() {
        return vault;
    }

    /** Runs off the window thread; the answer or the problem comes back on it. */
    public <T> void run(Callable<T> what, Consumer<T> done, Consumer<Exception> failed) {
        work.execute(() -> {
            try {
                T result = what.call();
                Platform.runLater(() -> done.accept(result));
            } catch (Exception e) {
                AppLog.error("«Сейф»", e);
                Platform.runLater(() -> failed.accept(e));
            } catch (Throwable t) { // a missing library or module: still an answer, not an endless wait
                AppLog.error("«Сейф»", t);
                Platform.runLater(() -> failed.accept(new IllegalStateException(t.toString(), t)));
            }
        });
    }

    /** The user did something in «Сейф». */
    public void touch() {
        lastTouch = System.currentTimeMillis();
    }

    /** Locks when nothing happened for so many minutes. @return true when it locked now */
    public boolean lockIfIdle(int minutes) {
        if (minutes <= 0 || !vault.isOpen()) return false;
        if (System.currentTimeMillis() - lastTouch < minutes * 60_000L) return false;
        vault.lock();
        return true;
    }
}
