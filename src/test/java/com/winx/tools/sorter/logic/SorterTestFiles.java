package com.winx.tools.sorter.logic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

/** Helpers shared by the sorter tests. */
final class SorterTestFiles {

    /** "Now" for all tests; files are created an hour older unless stated otherwise. */
    static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("UTC"));

    private SorterTestFiles() {}

    static Path file(Path dir, String name, int size) throws IOException {
        return file(dir, name, size, NOW.minus(Duration.ofHours(1)));
    }

    static Path file(Path dir, String name, int size, Instant modified) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, new byte[size]);
        Files.setLastModifiedTime(p, FileTime.from(modified));
        return p;
    }

    static SorterPlanner planner(boolean includeOther) {
        return new SorterPlanner(new SorterRules(SorterRules.defaults(), includeOther), SorterPlanner.DEFAULT_MIN_AGE, CLOCK);
    }

    /** Every path under {@code root}, relative, sorted: a cheap snapshot of the tree. */
    static List<String> tree(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> !p.equals(root)).map(p -> root.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
    }
}
