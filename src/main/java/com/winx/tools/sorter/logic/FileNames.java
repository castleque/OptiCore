package com.winx.tools.sorter.logic;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Picks a free name so nothing is ever overwritten (SRS FR-S07). */
public final class FileNames {

    private FileNames() {}

    /**
     * {@code dir/name} if free, otherwise {@code dir/name (1).ext}, {@code (2)}, ...
     */
    public static Path freeTarget(Path dir, String fileName) {
        Path candidate = dir.resolve(fileName);
        if (!exists(candidate)) {
            return candidate;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int n = 1; ; n++) {
            candidate = dir.resolve(base + " (" + n + ")" + ext);
            if (!exists(candidate)) {
                return candidate;
            }
        }
    }

    private static boolean exists(Path p) {
        return Files.exists(p, LinkOption.NOFOLLOW_LINKS);
    }
}
