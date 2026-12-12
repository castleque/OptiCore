package com.winx.tools.transfer.logic;

import com.winx.tools.transfer.proto.Sink;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.function.Supplier;

/** Received files in a folder of the computer. A file has its own name only when it is complete. */
public final class FolderSink implements Sink {

    private final Supplier<Path> folder;

    public FolderSink(Supplier<Path> folder) {
        this.folder = folder;
    }

    @Override
    public Target create(String path, long size, long modified) throws IOException {
        Path root = folder.get().toAbsolutePath().normalize();
        Path wanted = root.resolve(path).normalize();
        if (!wanted.startsWith(root) || wanted.equals(root)) throw new IOException("outside the folder");
        Files.createDirectories(wanted.getParent());
        if (size > 0 && Files.getFileStore(wanted.getParent()).getUsableSpace() < size) throw new IOException("no space");
        Path part = Files.createTempFile(wanted.getParent(), "opticore-", ".part");
        OutputStream out = new BufferedOutputStream(Files.newOutputStream(part), 1 << 20);
        return new Target() {
            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public Object finish() throws IOException {
                out.close();
                if (modified > 0) Files.setLastModifiedTime(part, FileTime.fromMillis(modified));
                for (int n = 1; n < 10_000; n++) {
                    try {
                        return Files.move(part, numbered(wanted, n));
                    } catch (FileAlreadyExistsException e) {
                        // try the next number
                    }
                }
                throw new IOException("too many files with this name");
            }

            @Override
            public void abort() {
                try {
                    out.close();
                } catch (IOException e) {
                    // it is deleted anyway
                }
                try {
                    Files.deleteIfExists(part);
                } catch (IOException e) {
                    part.toFile().deleteOnExit();
                }
            }
        };
    }

    /** "a.txt" → "a (2).txt" */
    private static Path numbered(Path p, int n) {
        if (n == 1) return p;
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return p.resolveSibling(dot > 0 ? name.substring(0, dot) + " (" + n + ")" + name.substring(dot) : name + " (" + n + ")");
    }
}
