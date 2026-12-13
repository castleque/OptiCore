package com.winx.core;

import com.sun.jna.platform.win32.KnownFolders;
import com.sun.jna.platform.win32.Shell32Util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * All filesystem locations OptiCore uses. Paths come from environment variables and
 * Windows Known Folders, never from hard-coded user names.
 */
public final class AppPaths {

    private static final String APP_DIR_NAME = "OptiCore";
    /** Folder of versions released before the rename to OptiCore. */
    private static final String OLD_DIR_NAME = "WINX";

    private final Path dataDir;

    /** Uses {@code %APPDATA%\OptiCore}; moves an old {@code %APPDATA%\WINX} there first. */
    public static AppPaths fromEnvironment() {
        if (Os.LINUX) return new AppPaths(linuxConfig().resolve(APP_DIR_NAME));
        String appData = System.getenv("APPDATA");
        Path base = appData != null && !appData.isBlank()
                ? Path.of(appData)
                : Path.of(System.getProperty("user.home"), "AppData", "Roaming");
        return new AppPaths(dataDirIn(base));
    }

    private static Path linuxConfig() {
        String dir = System.getenv("XDG_CONFIG_HOME");
        return dir != null && dir.startsWith("/") ? Path.of(dir) : Path.of(System.getProperty("user.home"), ".config");
    }

    /** {@code XDG_DOWNLOAD_DIR="$HOME/Загрузки"} from user-dirs.dirs; null when it is not there. */
    static Path xdgDownloads(String userDirs, String home) {
        for (String line : userDirs.split("\n")) {
            String s = line.trim();
            if (!s.startsWith("XDG_DOWNLOAD_DIR=")) continue;
            String p = s.substring(s.indexOf('=') + 1).replace("\"", "").replace("$HOME", home);
            while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
            return p.startsWith("/") && !p.equals(home) ? Path.of(p) : null; // the home folder itself means "not set"
        }
        return null;
    }

    /**
     * {@code base\OptiCore}. If only the old {@code base\WINX} exists, it is renamed, so
     * settings, history and the undo journals carry over. If the rename fails (an old
     * copy is still running and holds a file open), the old folder is used this time.
     */
    static Path dataDirIn(Path base) {
        Path dir = base.resolve(APP_DIR_NAME);
        Path old = base.resolve(OLD_DIR_NAME);
        if (Files.exists(dir) || !Files.isDirectory(old)) return dir;
        try {
            Files.move(old, dir, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            for (String stale : new String[]{"winx.lock", "winx.port"}) {
                Files.deleteIfExists(dir.resolve(stale));
            }
            return dir;
        } catch (IOException e) {
            return old;
        }
    }

    /** For tests: keep every file under the given directory. */
    public AppPaths(Path dataDir) {
        this.dataDir = dataDir;
        try {
            Files.createDirectories(dataDir);
            Files.createDirectories(actionsDir());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create data directory " + dataDir, e);
        }
    }

    public Path dataDir()      { return dataDir; }
    public Path settingsFile() { return dataDir.resolve("settings.json"); }
    public Path historyFile()  { return dataDir.resolve("history.json"); }
    public Path actionsDir()   { return dataDir.resolve("actions"); }
    public Path actionsLog()   { return dataDir.resolve("actions.log"); }
    public Path techLogPattern() { return dataDir.resolve("opticore%g.log"); }
    public Path lockFile()     { return dataDir.resolve("opticore.lock"); }
    public Path portFile()     { return dataDir.resolve("opticore.port"); }

    /** The user's Downloads folder, which may have been moved to another drive. */
    public static Path downloadsDir() {
        if (Os.LINUX) {
            String home = System.getProperty("user.home");
            try {
                Path p = xdgDownloads(Files.readString(linuxConfig().resolve("user-dirs.dirs")), home);
                if (p != null) return p;
            } catch (IOException e) {
                // no such file: the usual name
            }
            return Path.of(home, "Downloads");
        }
        try {
            String p = Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Downloads);
            if (p != null && !p.isBlank()) {
                return Path.of(p);
            }
        } catch (RuntimeException | UnsatisfiedLinkError ignored) {
            // fall through to the default location
        }
        return Path.of(System.getProperty("user.home"), "Downloads");
    }

    /** {@code %TEMP%} of the current user. */
    public static Path userTempDir() {
        String temp = System.getenv("TEMP");
        return temp != null ? Path.of(temp) : Path.of(System.getProperty("java.io.tmpdir"));
    }
}
