package com.winx.tools.cleaner.logic;

import java.util.List;

import static com.winx.core.L.tr;

/**
 * One kind of junk: what it is, where it lives and how careful to be with it.
 *
 * @param roots          folders whose CONTENTS may be deleted. {@code %VAR%} are environment
 *                       variables; a path segment may contain {@code *} (e.g. every browser profile)
 * @param fileGlob       only these file names (e.g. {@code {thumbcache_*,iconcache_*}.db}); null = all
 * @param admin          needs administrator rights
 * @param preset         which one-click mode ticks it
 * @param aged           files younger than the minimum age (24 h) are always kept
 * @param beyondWindows  the built-in Windows Disk Cleanup / Storage Sense does not clean this
 * @param processes      program executables; while one runs, fresh files are kept and the user is warned
 * @param services       Windows services that lock these files: stopped while cleaning, started again after
 * @param app            the program it belongs to, e.g. "Яндекс Браузер" or "драйвер NVIDIA"; null for Windows itself
 * @param installedAt    folders that exist when that program is installed (same syntax as roots): they tell
 *                       "installed, nothing to clean" from "not installed"; empty = cannot tell
 */
public record CleanCategory(String id, Group group, String title, String about, List<String> roots,
                            String fileGlob, boolean admin, Preset preset, boolean aged, boolean beyondWindows,
                            List<String> processes, Kind kind, List<String> services, String app, List<String> installedAt) {

    public CleanCategory(String id, Group group, String title, String about, List<String> roots,
                         String fileGlob, boolean admin, Preset preset, boolean aged, boolean beyondWindows,
                         List<String> processes, Kind kind, List<String> services) {
        this(id, group, title, about, roots, fileGlob, admin, preset, aged, beyondWindows, processes, kind, services,
                null, List.of());
    }

    /** Is the program on this computer: by {@link #installedAt}. */
    public enum Install { INSTALLED, NOT_INSTALLED, UNKNOWN }

    public enum Group {
        SYSTEM(tr("Система")),
        BROWSERS(tr("Браузеры")),
        APPS(tr("Программы")),
        GAMES(tr("Игры")),
        GPU(tr("Видеокарта")),
        DEV(tr("Разработка"));

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** QUICK: ticked by «Быстро» and «Тщательно»; DEEP: only by «Тщательно»; MANUAL: never by a preset. */
    public enum Preset { QUICK, DEEP, MANUAL }

    public enum Kind {
        FILES, RECYCLE_BIN,
        /** Earlier versions of Snap programs; see {@link SystemJunk}. */
        OLD_SNAPS,
        /** The old part of the Linux system log; see {@link SystemJunk}. */
        SYSTEM_LOG,
        /** Packages that nothing needs any more, earlier kernels included; see {@link SystemJunk}. */
        UNUSED_PACKAGES,
        /** Parts of Flatpak that no installed program uses; see {@link SystemJunk}. */
        UNUSED_FLATPAK;

        /** Counted and removed through the commands of the system, not file by file. */
        public boolean byCommand() {
            return this != FILES && this != RECYCLE_BIN;
        }
    }

    public boolean inQuick() {
        return preset == Preset.QUICK;
    }

    public boolean inDeep() {
        return preset == Preset.QUICK || preset == Preset.DEEP;
    }
}
