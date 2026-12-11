package com.winx.tools.cleaner.logic;

import java.io.File;

/** Free and total space of the Windows drive (usually C:). */
public record DiskSpace(String drive, long free, long total) {

    /** Below this share of free space the Overview warns. */
    public static final double LOW = 0.10;

    public static DiskSpace system() {
        String drive = System.getenv().getOrDefault("SystemDrive", "C:");
        File root = new File(drive + "\\");
        return new DiskSpace(drive, root.getUsableSpace(), root.getTotalSpace());
    }

    public double freeFraction() {
        return total <= 0 ? 0 : (double) free / total;
    }

    public boolean low() {
        return total > 0 && freeFraction() < LOW;
    }
}
