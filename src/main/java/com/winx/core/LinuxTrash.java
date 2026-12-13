package com.winx.core;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.Stream;

/**
 * The trash of the Linux desktop (freedesktop.org Trash specification): {@code files} holds what was
 * deleted, {@code info} where it came from, so a file manager can put it back.
 */
final class LinuxTrash {

    private final Path files;
    private final Path info;

    LinuxTrash(Path trash) {
        files = trash.resolve("files");
        info = trash.resolve("info");
    }

    static LinuxTrash user() {
        String data = System.getenv("XDG_DATA_HOME");
        Path base = data != null && data.startsWith("/") ? Path.of(data) : Path.of(System.getProperty("user.home"), ".local", "share");
        return new LinuxTrash(base.resolve("Trash"));
    }

    RecycleBinApi.Info query() throws IOException {
        if (!Files.isDirectory(files)) return new RecycleBinApi.Info(0, 0);
        long items;
        try (Stream<Path> s = Files.list(files)) {
            items = s.count();
        }
        long[] bytes = new long[1];
        Files.walkFileTree(files, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                if (a.isRegularFile()) bytes[0] += a.size();
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path p, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
        return new RecycleBinApi.Info(bytes[0], items);
    }

    /** True when nothing is left. Links are deleted themselves, not what they point to. */
    boolean empty() throws IOException {
        for (Path dir : new Path[]{files, info}) {
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) continue;
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                    delete(p);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path p, IOException e) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path p, IOException e) {
                    if (!p.equals(dir)) delete(p);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        return query().items() == 0;
    }

    private static void delete(Path p) {
        try {
            Files.delete(p);
        } catch (IOException e) {
            AppLog.warn("Stays in the trash: " + e.getMessage());
        }
    }

    /** False when the file is on another disk or may not be moved; it is not touched then. */
    boolean move(Path file) {
        Path from = file.toAbsolutePath().normalize();
        String name = from.getFileName().toString();
        Path note = null;
        try {
            Files.createDirectories(files);
            Files.createDirectories(info);
            String text = "[Trash Info]\nPath=" + encode(from) + "\nDeletionDate="
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")) + "\n";
            for (int n = 1; ; n++) {
                String free = n == 1 ? name : name + "." + n;
                Path target = files.resolve(free);
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    Path mine = info.resolve(free + ".trashinfo");
                    Files.writeString(mine, text, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                    note = mine;
                } catch (FileAlreadyExistsException e) {
                    continue; // another file had this name
                }
                Files.move(from, target, StandardCopyOption.ATOMIC_MOVE);
                return true;
            }
        } catch (IOException e) {
            if (note != null) delete(note);
            return false;
        }
    }

    static String encode(Path p) {
        try {
            return new java.net.URI(null, null, p.toString().replace('\\', '/'), null).toASCIIString();
        } catch (java.net.URISyntaxException e) {
            return p.toString();
        }
    }
}
