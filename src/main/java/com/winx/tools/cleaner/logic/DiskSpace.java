package com.winx.tools.cleaner.logic;

import java.io.File;

/** Free and total space of the Windows drive (usually C:). */
public record DiskSpace(String drive, long free, long total) {

    /** Below this share of free space the Overview warns. */
    public static final double LOW = 0.10;

    public static DiskSpace system() {
        if (com.winx.core.Os.LINUX) return home();
        String drive = System.getenv().getOrDefault("SystemDrive", "C:");
        File root = new File(drive + "\\");
        return new DiskSpace(drive, root.getUsableSpace(), root.getTotalSpace());
    }

    /** Linux: the disk with the user's files, which is often a separate one. */
    private static DiskSpace home() {
        File home = new File(System.getProperty("user.home"));
        String name = "/";
        try {
            String store = java.nio.file.Files.getFileStore(home.toPath()).toString(); // "/home (/dev/sda2)"
            int at = store.indexOf(" (");
            if (at > 0) name = store.substring(0, at);
        } catch (java.io.IOException | RuntimeException e) {
            // the numbers are still right
        }
        return new DiskSpace(name, home.getUsableSpace(), home.getTotalSpace());
    }

    public double freeFraction() {
        return total <= 0 ? 0 : (double) free / total;
    }

    public boolean low() {
        return total > 0 && freeFraction() < LOW;
    }
}
