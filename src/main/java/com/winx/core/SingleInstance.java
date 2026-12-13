package com.winx.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/**
 * Keeps WINX to one running copy. The first copy holds a file lock and listens on a
 * loopback port; a second copy pokes that port (so the first window comes to the front)
 * and exits.
 */
public final class SingleInstance implements AutoCloseable {

    private static final String ACTIVATE = "ACTIVATE";
    private static final int CONNECT_TIMEOUT_MS = 500;

    private final AppPaths paths;
    private FileChannel channel;
    private FileLock lock;
    private ServerSocket server;

    public SingleInstance(AppPaths paths) {
        this.paths = paths;
    }

    /**
     * Tries to become the only instance, retrying for {@code waitMs} (used after an
     * elevation relaunch while the old copy is closing).
     */
    public boolean acquire(long waitMs) {
        long deadline = System.currentTimeMillis() + waitMs;
        do {
            if (tryLock()) {
                return true;
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The lock lives as long as the process, so a crashed copy of the program never blocks the next start. */
    private boolean tryLock() {
        try {
            channel = FileChannel.open(paths.lockFile(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = channel.tryLock();
            if (lock == null) {
                channel.close();
                return false;
            }
            return true;
        } catch (IOException | OverlappingFileLockException e) {
            return false;
        }
    }

    /** Starts listening for "bring to front" requests from later copies. */
    public void listen(Runnable onActivate) {
        try {
            server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
            Files.writeString(paths.portFile(), Integer.toString(server.getLocalPort()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            AppLog.error("Single-instance listener failed", e);
            return;
        }
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept(); InputStream in = s.getInputStream()) {
                    String msg = new String(in.readNBytes(ACTIVATE.length()), StandardCharsets.US_ASCII);
                    if (ACTIVATE.equals(msg)) {
                        onActivate.run();
                    }
                } catch (IOException ignored) {
                    // socket closed on exit, or a stray connection
                }
            }
        }, "winx-single-instance");
        t.setDaemon(true);
        t.start();
    }

    /** Asks the running copy to show its window. */
    public void activateRunningInstance() {
        try {
            int port = Integer.parseInt(Files.readString(paths.portFile(), StandardCharsets.UTF_8).trim());
            try (Socket s = new Socket()) {
                s.connect(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port), CONNECT_TIMEOUT_MS);
                OutputStream out = s.getOutputStream();
                out.write(ACTIVATE.getBytes(StandardCharsets.US_ASCII));
            }
        } catch (IOException | NumberFormatException e) {
            AppLog.warn("Could not reach the running WINX: " + e.getMessage());
        }
    }

    @Override
    public void close() {
        try {
            if (server != null) server.close();
            if (lock != null) lock.release();
            if (channel != null) channel.close();
        } catch (IOException ignored) {
            // exiting anyway
        }
    }
}
