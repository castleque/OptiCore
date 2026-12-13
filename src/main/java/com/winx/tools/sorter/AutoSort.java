package com.winx.tools.sorter;

import com.winx.core.ActionLog;
import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.CancellationToken;
import com.winx.core.Format;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import com.winx.tools.sorter.logic.SortJournal;
import com.winx.tools.sorter.logic.SortPlan;
import com.winx.tools.sorter.logic.SorterExecutor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;

import static com.winx.core.L.tr;

/**
 * One sort with no window, started by the scheduled task ({@code OptiCore.exe --auto-sort}).
 * Uses the same folder, rules and options as the Sorter screen, writes the same undo
 * journal (so it can be undone from the screen) and one line in the action log. JavaFX is
 * never started. When files were moved, a Windows notification says so; clicking it opens
 * the Sorter screen.
 */
public final class AutoSort {

    /** What one automatic sort did. */
    record Outcome(int moved, long bytes, String logLine) {}

    private AutoSort() {}

    /** Entry point for the {@code --auto-sort} flag. */
    public static void run() {
        AppPaths paths = AppPaths.fromEnvironment();
        AppLog.init(paths);
        try {
            Settings settings = new SettingsStore(paths.settingsFile()).load();
            Outcome o = sortOnce(paths, settings.sorter, Clock.systemDefaultZone());
            if (o != null) {
                new ActionLog(paths.actionsLog()).append("sorter", o.logLine());
                notifyUser(o, SorterTool.folder(settings.sorter));
            }
        } catch (Exception e) {
            AppLog.error("Automatic sort failed", e);
        }
    }

    /** Sorts the folder once. Returns null when nothing was moved. Package-private for tests. */
    static Outcome sortOnce(AppPaths paths, Settings.Sorter s, Clock clock) throws java.io.IOException {
        Path folder = SorterTool.folder(s);
        if (!Files.isDirectory(folder)) {
            AppLog.warn("Automatic sort: folder not found: " + folder);
            return null;
        }
        CancellationToken token = new CancellationToken();
        SortPlan plan = SorterTool.planner(s, clock).scan(folder, ProgressListener.NONE, token);
        if (plan.items().isEmpty()) {
            AppLog.info("Automatic sort: nothing to sort in " + folder);
            return null;
        }
        SorterExecutor.Result r = new SorterExecutor(paths.actionsDir(), SorterTool.grouping(s), clock)
                .execute(folder, plan.items(), ProgressListener.NONE, token);
        if (r.journal() != null) {
            // mark it, so the Sorter screen can say "sorted automatically"
            SortJournal.load(r.journal()).markAuto().save(r.journal());
        }
        String line = String.format(Locale.ROOT, tr("Автосортировка: перемещено %d %s (%s) · пропущено %d · ошибок %d · %s"),
                r.moved(), SorterTool.files(r.moved()), Format.bytes(r.movedBytes()), r.skipped(), r.errors(), folder);
        AppLog.info(line);
        return r.moved() > 0 ? new Outcome(r.moved(), r.movedBytes(), line) : null;
    }

    /** A Windows notification. Clicking it opens OptiCore on the Sorter screen, where it can be undone. */
    private static void notifyUser(Outcome o, Path folder) {
        com.winx.core.TrayNotice.show(
                tr("Разложено {0} {1} · {2}", o.moved(), SorterTool.files(o.moved()), Format.bytes(o.bytes())),
                com.winx.core.Os.LINUX ? tr("Папка «{0}». Отменить можно в OptiCore, на экране «Сортировка».", folder.getFileName())
                        : tr("Папка «{0}». Нажмите, чтобы посмотреть или отменить.", folder.getFileName()), "sorter");
    }
}
