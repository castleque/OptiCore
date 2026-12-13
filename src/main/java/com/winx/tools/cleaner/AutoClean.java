package com.winx.tools.cleaner;

import com.winx.core.ActionLog;
import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.CancellationToken;
import com.winx.core.Format;
import com.winx.core.Privileges;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import com.winx.core.TrayNotice;
import com.winx.tools.cleaner.logic.CleanCategory;
import com.winx.tools.cleaner.logic.CleanHistory;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.tools.cleaner.logic.DiskSpace;

import java.time.Clock;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * One cleanup with no window, started by the scheduled task ({@code OptiCore.exe --auto-clean}).
 * Cleans the categories ticked on the Cleaner screen, except the Recycle Bin and anything
 * that needs administrator rights. Writes history and the action log, then shows a notification.
 */
public final class AutoClean {

    public static final String FLAG = "--auto-clean";
    public static final String TASK_NAME = "OptiCore AutoClean";

    /** Below this nothing is worth a notification. */
    private static final long NOTIFY_FROM = 1024 * 1024;

    private AutoClean() {}

    /** Cleaning started by the Windows scheduler, without a window. The recycle bin is never emptied this way. */
    public static void run() {
        AppPaths paths = AppPaths.fromEnvironment();
        AppLog.init(paths);
        try {
            Settings settings = new SettingsStore(paths.settingsFile()).load();
            List<CleanCategory> chosen = CleanerTool.selected(settings.cleaner).stream()
                    .filter(c -> c.kind() != CleanCategory.Kind.RECYCLE_BIN)
                    .toList();
            long before = DiskSpace.system().free();
            Cleaner cleaner = CleanerTool.cleaner(settings.cleaner, Privileges.isAdmin(), Clock.systemDefaultZone());
            CancellationToken t = new CancellationToken();
            List<Cleaner.CategoryScan> scan = cleaner.scan(chosen, ProgressListener.NONE, t).stream()
                    .filter(s -> !s.blocked() && s.files() > 0).toList();
            Cleaner.CleanResult r = cleaner.clean(scan, ProgressListener.NONE, t);
            long after = DiskSpace.system().free();
            new CleanHistory(paths.historyFile()).add(CleanerTool.entry(r, true, before, after));
            String line = tr("Автоочистка: освобождено {0} · удалено {1} · пропущено {2}", Format.bytes(r.freedBytes()), r.deletedFiles(), r.skippedFiles());
            AppLog.info(line);
            new ActionLog(paths.actionsLog()).append("cleaner", line);
            if (r.freedBytes() >= NOTIFY_FROM) {
                TrayNotice.show(tr("Освобождено {0}", Format.bytes(r.freedBytes())),
                        // a notification on Linux cannot be clicked
                        com.winx.core.Os.LINUX ? tr("Автоочистка OptiCore: удалено {0} {1}.", r.deletedFiles(), CleanerTool.files(r.deletedFiles()))
                                : tr("Автоочистка OptiCore: удалено {0} {1}. Нажмите, чтобы открыть.", r.deletedFiles(), CleanerTool.files(r.deletedFiles())), "cleaner");
            }
        } catch (Exception e) {
            AppLog.error("Automatic cleaning failed", e);
        }
    }
}
