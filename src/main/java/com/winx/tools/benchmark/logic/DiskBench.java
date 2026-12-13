package com.winx.tools.benchmark.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;
import com.winx.core.Os;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.DoubleConsumer;

/**
 * Disk speed on one temporary file (SRS FR-B04…FR-B06). The file bypasses the Windows cache
 * ({@code ExtendedOpenOption.DIRECT}) when the disk allows it; otherwise results are marked as
 * possibly cached. The file is always deleted, also after an error or a cancel.
 */
public final class DiskBench implements AutoCloseable {

    public static final long MB = 1024 * 1024;
    /** Free space that must stay after the test file is written (FR-B05). */
    public static final long RESERVE = 1024 * MB;
    private static final String FOLDER = "OptiCore-bench";
    static final int SEQ_BLOCK = (int) MB;
    static final int RANDOM_BLOCK = 4096;

    private final Path file;
    private final long size;
    private final int align;
    private final boolean direct;

    /**
     * @param dir  folder on the disk to test
     * @param size file size, rounded down to whole MB
     */
    public DiskBench(Path dir, long size) throws IOException {
        Files.createDirectories(dir);
        this.file = dir.resolve("OptiCore-bench-" + UUID.randomUUID().toString().substring(0, 8) + ".tmp");
        this.size = Math.max(MB, size / MB * MB);
        this.align = (int) Math.max(4096, blockSize(dir));
        this.direct = probeDirect();
        file.toFile().deleteOnExit();
    }

    /** Folder for the test file: %TEMP% on the system drive, OptiCore-bench in the root of others. */
    public static Path folderFor(String root) {
        // /tmp is often kept in memory there, the home folder never
        if (Os.LINUX && root.equals("/")) return Path.of(System.getProperty("user.home"), ".cache", FOLDER);
        String sys = Os.systemRoot();
        if (root.equalsIgnoreCase(sys)) return Path.of(System.getProperty("java.io.tmpdir"));
        return Path.of(root, FOLDER);
    }

    /** Enough room for the file plus 1 GB reserve? */
    public static boolean enoughSpace(Path dir, long size) {
        try {
            Path probe = dir;
            while (probe != null && !Files.exists(probe)) probe = probe.getParent();
            if (probe == null) return false;
            return Files.getFileStore(probe).getUsableSpace() >= size + RESERVE;
        } catch (IOException e) {
            return false;
        }
    }

    public boolean direct() {
        return direct;
    }

    public Path file() {
        return file;
    }

    /** Writes the whole file sequentially and flushes it to the disk; MB/s. */
    public double write(CancellationToken t, DoubleConsumer progress) throws IOException {
        ByteBuffer buf = buffer(SEQ_BLOCK);
        Random r = new Random(5);
        byte[] fill = new byte[SEQ_BLOCK];
        r.nextBytes(fill); // incompressible, so a compressing drive cannot cheat
        long start = System.nanoTime();
        try (FileChannel ch = FileChannel.open(file, options(true))) {
            for (long pos = 0; pos < size; pos += SEQ_BLOCK) {
                t.throwIfCancelled();
                buf.clear();
                buf.put(fill);
                buf.flip();
                while (buf.hasRemaining()) ch.write(buf, pos + buf.position());
                progress.accept((double) (pos + SEQ_BLOCK) / size);
            }
            ch.force(false);
        }
        return size / (double) MB / ((System.nanoTime() - start) / 1e9);
    }

    /** Reads the whole file sequentially; MB/s. Call after {@link #write}. */
    public double read(CancellationToken t, DoubleConsumer progress) throws IOException {
        ByteBuffer buf = buffer(SEQ_BLOCK);
        long start = System.nanoTime();
        try (FileChannel ch = FileChannel.open(file, options(false))) {
            for (long pos = 0; pos < size; pos += SEQ_BLOCK) {
                t.throwIfCancelled();
                buf.clear();
                while (buf.hasRemaining()) {
                    if (ch.read(buf, pos + buf.position()) < 0) break;
                }
                progress.accept((double) (pos + SEQ_BLOCK) / size);
            }
        }
        return size / (double) MB / ((System.nanoTime() - start) / 1e9);
    }

    /** Random 4 KB reads and writes, half each, one at a time; IOPS. Call after {@link #write}. */
    public double random(long ms, CancellationToken t) throws IOException {
        ByteBuffer buf = buffer(RANDOM_BLOCK);
        Random r = new Random(9);
        long blocks = size / RANDOM_BLOCK;
        long ops = 0;
        long start = System.nanoTime();
        long end = start + ms * 1_000_000;
        try (FileChannel ch = FileChannel.open(file, options(true))) {
            while (System.nanoTime() < end) {
                if ((ops & 63) == 0) t.throwIfCancelled();
                long pos = (long) (r.nextDouble() * blocks) * RANDOM_BLOCK;
                buf.clear();
                if ((ops & 1) == 0) {
                    while (buf.hasRemaining()) if (ch.read(buf, pos + buf.position()) < 0) break;
                } else {
                    while (buf.hasRemaining()) ch.write(buf, pos + buf.position());
                }
                ops++;
            }
            if (!direct) ch.force(false);
        }
        return ops / ((System.nanoTime() - start) / 1e9);
    }

    /**
     * Random 4 KB reads from {@code threads} threads at once — the queue depth an NVMe disk needs to
     * show its speed; IOPS. Reads only, so it costs an SSD nothing. Call after {@link #write}.
     */
    public double randomParallel(long ms, int threads, CancellationToken t) throws IOException, InterruptedException {
        long blocks = size / RANDOM_BLOCK;
        java.util.concurrent.atomic.LongAdder ops = new java.util.concurrent.atomic.LongAdder();
        java.util.concurrent.atomic.AtomicReference<IOException> error = new java.util.concurrent.atomic.AtomicReference<>();
        long start = System.nanoTime();
        long end = start + ms * 1_000_000;
        // one channel per thread: on Windows a FileChannel serves positional reads one at a time
        List<FileChannel> channels = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) channels.add(FileChannel.open(file, options(false)));
            List<Thread> workers = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int seed = i;
                FileChannel ch = channels.get(i);
                Thread th = new Thread(() -> {
                    ByteBuffer buf = buffer(RANDOM_BLOCK);
                    Random r = new Random(100 + seed);
                    long n = 0;
                    try {
                        while (System.nanoTime() < end && !t.isCancelled() && error.get() == null) {
                            long pos = (long) (r.nextDouble() * blocks) * RANDOM_BLOCK;
                            buf.clear();
                            while (buf.hasRemaining()) if (ch.read(buf, pos + buf.position()) < 0) break;
                            n++;
                        }
                    } catch (IOException e) {
                        error.compareAndSet(null, e);
                    }
                    ops.add(n);
                }, "disk-q32-" + i);
                th.setDaemon(true);
                th.start();
                workers.add(th);
            }
            for (Thread th : workers) th.join();
        } finally {
            for (FileChannel ch : channels) {
                try {
                    ch.close();
                } catch (IOException ignored) {
                    // the file is deleted on close() anyway
                }
            }
        }
        t.throwIfCancelled();
        if (error.get() != null) throw error.get();
        return ops.sum() / ((System.nanoTime() - start) / 1e9);
    }

    @Override
    public void close() {
        try {
            Files.deleteIfExists(file);
            Path dir = file.getParent();
            if (dir.getFileName() != null && dir.getFileName().toString().equals(FOLDER)) Files.deleteIfExists(dir); // ours
        } catch (DirectoryNotEmptyException e) {
            // another test is using it
        } catch (IOException e) {
            AppLog.warn("Cannot delete benchmark file " + file + ": " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ plumbing

    private OpenOption[] options(boolean write) {
        List<OpenOption> o = new ArrayList<>();
        o.add(StandardOpenOption.READ);
        if (write) {
            o.add(StandardOpenOption.WRITE);
            o.add(StandardOpenOption.CREATE);
        }
        if (direct) o.add(com.sun.nio.file.ExtendedOpenOption.DIRECT);
        return o.toArray(OpenOption[]::new);
    }

    /** A direct buffer aligned to the disk block, as unbuffered I/O requires. */
    private ByteBuffer buffer(int size) {
        return ByteBuffer.allocateDirect(size + align).alignedSlice(align).limit(size).slice();
    }

    /** Tries to open a file past the cache of Windows: not every file system allows it. */
    private boolean probeDirect() {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.DIRECT)) {
            ByteBuffer b = buffer(align);
            ch.write(b, 0);
            return true;
        } catch (IOException | UnsupportedOperationException | LinkageError e) {
            AppLog.info("Unbuffered disk I/O not available: " + e.getMessage());
            return false;
        }
    }

    private static long blockSize(Path dir) {
        try {
            return Files.getFileStore(dir).getBlockSize();
        } catch (IOException | UnsupportedOperationException e) {
            return 4096;
        }
    }
}
