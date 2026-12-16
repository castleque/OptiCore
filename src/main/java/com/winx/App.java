package com.winx;

import com.winx.core.ActionLog;
import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.Autostart;
import com.winx.core.Background;
import com.winx.core.L;
import com.winx.core.Os;
import com.winx.core.Privileges;
import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import com.winx.core.SingleInstance;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;
import com.winx.tools.ToolRegistry;
import com.winx.tools.sorter.SorterTool;
import com.winx.ui.MainWindow;
import com.winx.ui.components.WinxDialog;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.util.concurrent.CompletableFuture;

import static com.winx.core.L.tr;

/** JavaFX entry point. */
public final class App extends Application {

    private static final long RELAUNCH_WAIT_MS = 20_000;
    /** "--open=sorter" opens that screen right away (from the automatic sort notification). */
    public static final String OPEN_FLAG = "--open=";

    private final long startNanos = System.nanoTime();
    private AppPaths paths;
    private SingleInstance singleInstance;
    private boolean secondCopy;
    private SettingsStore store;
    private Settings settings;
    private boolean firstStart;
    private AppContext ctx;
    private MainWindow window;

    public static void main(String[] args) {
        launch(args);
    }

    /** Runs before the window exists: logging, single-instance check, settings. */
    @Override
    public void init() {
        paths = AppPaths.fromEnvironment();
        AppLog.init(paths);

        boolean relaunched = getParameters().getRaw().contains(Privileges.RELAUNCH_FLAG);
        singleInstance = new SingleInstance(paths);
        if (!singleInstance.acquire(relaunched ? RELAUNCH_WAIT_MS : 0)) {
            secondCopy = true;
            singleInstance.activateRunningInstance();
            return;
        }

        if (!Os.LINUX) Thread.ofVirtual().start(com.winx.setup.Setup::refreshEntry); // the number in "Installed apps" after an update
        firstStart = !java.nio.file.Files.exists(paths.settingsFile());
        store = new SettingsStore(paths.settingsFile());
        settings = store.load();
        // until the language is known, nothing with texts may be loaded
        if (settings.ui.language != null) createContext();
    }

    private void createContext() {
        L.use(settings);
        // OSHI start-up costs a few hundred ms: do it off the UI thread.
        CompletableFuture<SystemInfo> sysInfo = CompletableFuture.supplyAsync(SystemInfo::new);
        CompletableFuture<SystemInfo.Snapshot> snapshot = sysInfo.thenApplyAsync(SystemInfo::snapshot);
        sysInfo.exceptionally(t -> {
            AppLog.error("System info unavailable", t);
            return null;
        });

        ctx = new AppContext(paths, settings, store, new TaskRunner(),
                new ActionLog(paths.actionsLog()), sysInfo, snapshot, Privileges.isAdmin());
    }

    @Override
    public void start(Stage stage) {
        if (secondCopy) {
            Platform.exit();
            return;
        }
        installCrashHandler();
        com.winx.ui.Theme.configure(settings.ui.pixelFont);
        com.winx.ui.Theme.setLight(settings.ui.lightTheme);
        com.winx.ui.UiScale.set(settings.ui.scale);
        if (ctx == null) {
            Platform.setImplicitExit(false); // the language window closes before the main one opens
            settings.ui.language = com.winx.ui.LanguageDialog.choose();
            // the folders of someone who already sorted files keep their Russian names
            settings.sorter.folderLanguage = firstStart ? settings.ui.language : L.RU;
            store.save(settings);
            createContext();
        }

        com.winx.tools.transfer.TransferTool transfer = new com.winx.tools.transfer.TransferTool(ctx);
        ToolRegistry tools = Os.LINUX ? linuxTools(transfer) : windowsTools(transfer);

        window = new MainWindow(stage, ctx, tools);
        for (com.winx.tools.Tool t : tools.all()) if (t instanceof com.winx.tools.ResidentTool r) r.begin();
        Background.connect(this::backgroundChanged, () -> Platform.runLater(window::activate),
                () -> Platform.runLater(() -> new com.winx.ui.TrayMenu(window::activate, this::exit).show()));
        // started by Windows: wait near the clock
        if (!(getParameters().getRaw().contains(Autostart.FLAG) && Background.active())) window.show();
        getParameters().getRaw().stream().filter(a -> a.startsWith(OPEN_FLAG)).findFirst()
                .ifPresent(a -> window.openTool(a.substring(OPEN_FLAG.length())));
        if (getParameters().getRaw().contains(com.winx.update.Installer.DONE_FLAG)) window.updateFinished(true);
        if (getParameters().getRaw().contains(com.winx.update.Installer.FAILED_FLAG)) window.updateFinished(false);
        window.startUpdateChecks();
        singleInstance.listen(() -> Platform.runLater(window::activate));

        AppLog.info("Started in " + (System.nanoTime() - startNanos) / 1_000_000 + " ms, admin=" + ctx.admin());
    }

    private ToolRegistry windowsTools(com.winx.tools.transfer.TransferTool transfer) {
        com.winx.tools.clipboard.ClipboardTool clipboard = new com.winx.tools.clipboard.ClipboardTool(ctx);
        transfer.onText(clipboard::keep);
        return new ToolRegistry()
                // Оптимизация
                .register(new com.winx.tools.cleaner.CleanerTool(ctx))
                .register(com.winx.tools.tweaks.TweaksTool.all(ctx))
                // Инструменты
                .register(new SorterTool(ctx))
                .register(new com.winx.tools.preview.PreviewTool(ctx))
                .register(clipboard)
                .register(transfer)
                .register(new com.winx.tools.network.NetworkTool(ctx))
                .register(new com.winx.tools.benchmark.BenchmarkTool(ctx));
    }

    /** Without what is made of Windows itself: its settings, Explorer and the history of its clipboard. */
    private ToolRegistry linuxTools(com.winx.tools.transfer.TransferTool transfer) {
        return new ToolRegistry()
                .register(new com.winx.tools.cleaner.CleanerTool(ctx))
                .register(new com.winx.tools.tweaks.LinuxStartTool(ctx))
                .register(new com.winx.tools.tweaks.LinuxServicesTool(ctx))
                .register(new SorterTool(ctx))
                .register(transfer)
                .register(new com.winx.tools.network.NetworkTool(ctx))
                .register(new com.winx.tools.benchmark.BenchmarkTool(ctx));
    }

    /** With a tool on that works without the window, closing the window is not the end. */
    private void backgroundChanged() {
        boolean active = Background.active();
        Platform.runLater(() -> Platform.setImplicitExit(!active));
        Autostart.set(active && settings.autostart);
    }

    private void exit() {
        window.saveBounds();
        Platform.exit();
    }

    @Override
    public void stop() {
        Background.close();
        if (window != null) window.shutdown();
        if (ctx != null) {
            ctx.saveSettings();
            ctx.taskRunner().close();
        }
        if (singleInstance != null) singleInstance.close();
    }

    /** An unexpected error is logged and shown; it never closes the app (SRS NFR-11). */
    private static void installCrashHandler() {
        Thread.UncaughtExceptionHandler handler = (thread, error) -> {
            AppLog.error("Uncaught exception in " + thread.getName(), error);
            String title = tr("Что-то пошло не так");
            String text = tr("[ ERR ] {0}: {1}\n\nПодробности записаны в opticore0.log (Настройки → Данные).", error.getClass().getSimpleName(), error.getMessage());
            Runnable show = () -> {
                try {
                    WinxDialog.info(null, title, text);
                } catch (RuntimeException e) {
                    // our own window cannot open in a broken state: Windows can always show its own
                    AppLog.error("Error dialog failed", e);
                    if (Os.LINUX) return;
                    Thread t = new Thread(() -> com.sun.jna.Function.getFunction("user32", "MessageBoxW").invokeInt(new Object[]{null,
                            new com.sun.jna.WString(text), new com.sun.jna.WString("OptiCore · " + title), 0x10 /* MB_ICONERROR */}), "error-message");
                    t.setDaemon(true);
                    t.start();
                }
            };
            if (Platform.isFxApplicationThread()) show.run();
            else Platform.runLater(show);
        };
        Thread.setDefaultUncaughtExceptionHandler(handler);
        Thread.currentThread().setUncaughtExceptionHandler(handler);
    }
}
