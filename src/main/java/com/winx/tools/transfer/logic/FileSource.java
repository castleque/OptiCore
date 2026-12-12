package com.winx.tools.transfer.logic;

import com.winx.tools.transfer.proto.Source;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/** A file of the computer to send. */
public record FileSource(Path file, String path, long size, long modified) implements Source {

    @Override
    public InputStream open() throws IOException {
        return Files.newInputStream(file);
    }

    /** Files as they are, folders with everything inside. */
    public static List<FileSource> of(Collection<Path> chosen) throws IOException {
        List<FileSource> out = new ArrayList<>();
        for (Path p : chosen) {
            if (Files.isRegularFile(p)) {
                add(out, p, p.getFileName().toString());
            } else if (Files.isDirectory(p)) {
                Path from = p.toAbsolutePath().getParent() == null ? p : p.toAbsolutePath().getParent();
                try (Stream<Path> all = Files.walk(p.toAbsolutePath())) {
                    for (Path f : all.filter(Files::isRegularFile).toList()) add(out, f, from.relativize(f).toString().replace('\\', '/'));
                } catch (java.io.UncheckedIOException e) {
                    throw e.getCause();
                }
            }
        }
        return out;
    }

    private static void add(List<FileSource> out, Path f, String name) throws IOException {
        out.add(new FileSource(f, name, Files.size(f), Files.getLastModifiedTime(f).toMillis()));
    }
}
