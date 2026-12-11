package com.winx.tools.cleaner.logic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;

/**
 * The last check before a file is deleted (SRS FR-C08): its real location must be inside
 * the allowed folder. Resolving the parent folder with {@code toRealPath()} catches
 * {@code ..} tricks and junctions that point elsewhere. Links themselves are never deleted.
 */
public final class PathGuard {

    private final Path root;
    private final Path realRoot;
    /** Checked folders: a cleanup deletes many files from the same few folders. */
    private final Map<Path, Boolean> dirs = new HashMap<>();

    public PathGuard(Path root) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        this.realRoot = root.toRealPath();
    }

    public boolean isAllowed(Path file) {
        Path abs = file.toAbsolutePath();
        if (!abs.normalize().equals(abs) || !abs.startsWith(root) || abs.equals(root)) {
            return false; // contains "..", "." or lies outside
        }
        try {
            BasicFileAttributes a = Files.readAttributes(abs, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (a.isSymbolicLink() || a.isOther()) return false;
        } catch (IOException e) {
            return false;
        }
        Path parent = abs.getParent();
        return parent != null && dirs.computeIfAbsent(parent, this::insideRoot);
    }

    private boolean insideRoot(Path dir) {
        try {
            return dir.toRealPath().startsWith(realRoot);
        } catch (IOException e) {
            return false;
        }
    }
}
