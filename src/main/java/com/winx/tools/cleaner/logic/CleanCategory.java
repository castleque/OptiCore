package com.winx.tools.cleaner.logic;

import java.util.List;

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
 */
public record CleanCategory(String id, Group group, String title, String about, List<String> roots,
                            String fileGlob, boolean admin, Preset preset, boolean aged, boolean beyondWindows,
                            List<String> processes, Kind kind, List<String> services) {

    public enum Group {
        SYSTEM("Система"),
        BROWSERS("Браузеры"),
        APPS("Программы"),
        GAMES("Игры"),
        GPU("Видеокарта"),
        DEV("Разработка");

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

    public enum Kind { FILES, RECYCLE_BIN }

    public boolean inQuick() {
        return preset == Preset.QUICK;
    }

    public boolean inDeep() {
        return preset == Preset.QUICK || preset == Preset.DEEP;
    }
}
