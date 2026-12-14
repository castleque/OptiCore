package com.winx.tools.cleaner.logic;

import com.winx.core.CancellationToken;
import com.winx.core.Os;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;
import com.winx.tools.cleaner.logic.Cleaner.FileEntry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Junk of Linux that must not be deleted as plain files: earlier versions of Snap programs and the old part
 * of the system log. Here it is only counted; the system's own commands remove it.
 */
class SystemJunk {

    /** This much of the newest log stays. */
    static final int KEEP_LOG_MB = 200;

    /** "firefox 128.0 4650 latest/stable mozilla** disabled": the last word tells that a newer version is in use. */
    private static final Pattern OLD_SNAP = Pattern.compile("([a-z0-9][a-z0-9-]*(?:_[a-z0-9]+)?)\\s+\\S+\\s+(x?\\d+)\\s.*\\s(?:\\S+,)?disabled(?:,\\S+)?\\s*");

    private record Snap(String name, String revision) {}

    private final Path snaps;
    private final Path log;
    private final Function<String[], String> run;

    SystemJunk() {
        this(Path.of("/var/lib/snapd/snaps"), Path.of("/var/log/journal"), cmd -> Os.output(180, cmd));
    }

    /** For tests: other folders and commands. */
    SystemJunk(Path snaps, Path log, Function<String[], String> run) {
        this.snaps = snaps;
        this.log = log;
        this.run = run;
    }

    /** What would be removed. */
    List<FileEntry> find(Kind kind) {
        return kind == Kind.OLD_SNAPS ? oldSnaps().stream().map(this::file).toList() : oldLog();
    }

    void remove(Kind kind, CancellationToken t) {
        if (kind == Kind.SYSTEM_LOG) {
            run.apply(new String[]{"journalctl", "--vacuum-size=" + KEEP_LOG_MB + "M"});
            return;
        }
        for (Snap s : oldSnaps()) {
            t.throwIfCancelled();
            run.apply(new String[]{"snap", "remove", s.name(), "--revision=" + s.revision()});
        }
    }

    private List<Snap> oldSnaps() {
        String text = run.apply(new String[]{"snap", "list", "--all"});
        if (text == null) return List.of();
        return text.lines().map(OLD_SNAP::matcher).filter(Matcher::matches).map(m -> new Snap(m.group(1), m.group(2))).toList();
    }

    private FileEntry file(Snap s) {
        Path p = snaps.resolve(s.name() + "_" + s.revision() + ".snap");
        return new FileEntry(p, size(p));
    }

    /** Closed files of the log, oldest first, until the rest fits. The files being written ("system.journal") stay and do not count, as in journalctl. */
    private List<FileEntry> oldLog() {
        List<FileEntry> all = new ArrayList<>();
        try (Stream<Path> files = Files.walk(log, 2)) {
            files.filter(p -> p.getFileName().toString().matches(".+@.*\\.journal~?")).forEach(p -> all.add(new FileEntry(p, size(p))));
        } catch (IOException | UncheckedIOException e) {
            return List.of();
        }
        all.sort(Comparator.comparingLong(f -> f.path().toFile().lastModified()));
        long left = all.stream().mapToLong(FileEntry::size).sum();
        List<FileEntry> old = new ArrayList<>();
        for (FileEntry f : all) {
            if (left <= KEEP_LOG_MB * 1024L * 1024) break;
            old.add(f);
            left -= f.size();
        }
        return old;
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }
}
