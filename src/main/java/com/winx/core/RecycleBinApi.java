package com.winx.core;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Path;

import static com.winx.core.L.tr;

/** The Windows Recycle Bin: its size, emptying it, and sending one file into it. */
public final class RecycleBinApi {

    /** Size and number of items, all drives together. */
    public record Info(long bytes, long items) {}

    private RecycleBinApi() {}

    /** Null if Windows could not tell. */
    public static Info query() {
        if (Os.LINUX) {
            try {
                return LinuxTrash.user().query();
            } catch (IOException e) {
                AppLog.warn("Trash size unknown: " + e.getMessage());
                return null;
            }
        }
        try {
            Win32.RecycleBinInfo info = new Win32.RecycleBinInfo();
            int hr = Win32.Shell32Bin.INSTANCE.SHQueryRecycleBin(null, info);
            return hr == 0 ? new Info(info.i64Size, info.i64NumItems) : null;
        } catch (Throwable t) {
            AppLog.warn("Recycle Bin size unknown: " + t.getMessage());
            return null;
        }
    }

    /** Empties the Recycle Bin of every drive, silently. Returns true on success (also when it was empty). */
    public static boolean empty() {
        if (Os.LINUX) {
            try {
                return LinuxTrash.user().empty();
            } catch (IOException e) {
                AppLog.error("Cannot empty the trash", e);
                return false;
            }
        }
        try {
            int flags = Win32.Shell32Bin.SHERB_NOCONFIRMATION | Win32.Shell32Bin.SHERB_NOPROGRESSUI
                    | Win32.Shell32Bin.SHERB_NOSOUND;
            int hr = Win32.Shell32Bin.INSTANCE.SHEmptyRecycleBin(null, null, flags);
            // E_UNEXPECTED (0x8000FFFF) is returned when the bin is already empty
            return hr == 0 || hr == 0x8000FFFF;
        } catch (Throwable t) {
            AppLog.error("Cannot empty the Recycle Bin", t);
            return false;
        }
    }

    /** Moves one file or folder to the Recycle Bin. False if it could not (busy, no access). */
    public static boolean moveToTrash(Path p) {
        if (Os.LINUX) {
            if (LinuxTrash.user().move(p)) return true;
            // another disk has a trash of its own, and the desktop knows where
            Os.output(60, "gio", "trash", p.toAbsolutePath().toString());
            return !java.nio.file.Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        }
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)) {
            throw new IllegalStateException(tr("Корзина Windows недоступна: файлы не тронуты."));
        }
        return Desktop.getDesktop().moveToTrash(p.toFile());
    }
}
