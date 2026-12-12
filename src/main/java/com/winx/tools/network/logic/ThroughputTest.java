package com.winx.tools.network.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.winx.core.L.tr;

/**
 * Download or upload speed (SRS FR-N02, FR-N03): several parallel streams for a fixed time.
 * The first seconds (ramp-up) are not counted. Each stream grows its pieces until one takes
 * about a second, so slow and fast lines both get sensible requests.
 */
public final class ThroughputTest {

    public enum Direction { DOWNLOAD, UPLOAD }

    /** Live speed for the graph. */
    public interface Listener {
        /** @param seconds since the start; @param mbps speed over the last moment */
        void sample(double seconds, double mbps);
    }

    /**
     * @param mbps     measured speed after the ramp-up
     * @param samples  [seconds, mbps] pairs for the graph
     */
    public record Result(double mbps, long bytes, List<double[]> samples) {}

    public record Settings(int streams, long durationMs, long warmupMs, long sampleMs, long firstPiece, long maxPiece) {
        public static final Settings DEFAULT = new Settings(4, 10_000, 2_000, 250, 256 * 1024, 64L * 1024 * 1024);
    }

    private ThroughputTest() {}

    public static Result run(SpeedTestBackend prototype, Direction dir, Settings cfg, CancellationToken t, Listener l)
            throws InterruptedException {
        AtomicLong bytes = new AtomicLong();
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Exception> failure = new AtomicReference<>();
        AtomicLong okPieces = new AtomicLong();
        ExecutorService pool = Executors.newFixedThreadPool(cfg.streams(), r -> {
            Thread th = new Thread(r, "speed-" + dir.name().toLowerCase());
            th.setDaemon(true);
            return th;
        });
        List<SpeedTestBackend> backends = new ArrayList<>();
        for (int i = 0; i < cfg.streams(); i++) {
            SpeedTestBackend b = prototype.copy();
            backends.add(b);
            pool.execute(() -> worker(b, dir, cfg, bytes, stop, t, failure, okPieces));
        }

        List<double[]> samples = new ArrayList<>();
        long start = System.nanoTime();
        // live speed is averaged over the last second: upload pieces leave in bursts
        java.util.ArrayDeque<long[]> window = new java.util.ArrayDeque<>();
        window.add(new long[]{start, 0});
        long warmBytes = -1;
        long warmTime = 0;
        try {
            while (true) {
                Thread.sleep(cfg.sampleMs());
                long now = System.nanoTime();
                long elapsedMs = (now - start) / 1_000_000;
                long b = bytes.get();
                window.add(new long[]{now, b});
                while (window.size() > 2 && now - window.peekFirst()[0] > 1_000_000_000L) window.removeFirst();
                long[] first = window.peekFirst();
                double mbps = mbps(b - first[1], now - first[0]);
                double sec = elapsedMs / 1000.0;
                samples.add(new double[]{sec, mbps});
                l.sample(sec, mbps);
                if (warmBytes < 0 && elapsedMs >= cfg.warmupMs()) {
                    warmBytes = b;
                    warmTime = now;
                }
                if (t.isCancelled()) throw new java.util.concurrent.CancellationException("Cancelled by user");
                if (elapsedMs >= cfg.durationMs()) break;
                if (okPieces.get() == 0 && failure.get() != null && elapsedMs > 1000) break; // nothing works
            }
        } finally {
            stop.set(true);
            pool.shutdownNow();
            backends.forEach(SpeedTestBackend::close); // aborts transfers in flight, so cancel is quick
            pool.awaitTermination(2, TimeUnit.SECONDS);
        }
        long end = System.nanoTime();
        long total = bytes.get();
        if (total == 0 && failure.get() != null) {
            throw new IllegalStateException(tr("Сервер теста недоступен. Проверьте подключение."), failure.get());
        }
        double result = warmBytes < 0 ? mbps(total, end - start) : mbps(total - warmBytes, end - warmTime);
        return new Result(result, total, samples);
    }

    private static void worker(SpeedTestBackend b, Direction dir, Settings cfg, AtomicLong bytes, AtomicBoolean stop,
                               CancellationToken t, AtomicReference<Exception> failure, AtomicLong okPieces) {
        long piece = cfg.firstPiece();
        var stopNow = SpeedTestBackend.stopWhen(t, stop::get);
        while (!stopNow.getAsBoolean()) {
            long started = System.nanoTime();
            try {
                if (dir == Direction.DOWNLOAD) b.download(piece, bytes::addAndGet, stopNow);
                else b.upload(piece, bytes::addAndGet, stopNow);
                okPieces.incrementAndGet();
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                if (stopNow.getAsBoolean()) return;
                failure.compareAndSet(null, e);
                AppLog.warn("Speed test piece failed: " + e.getMessage());
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    return;
                }
                continue;
            }
            long tookMs = (System.nanoTime() - started) / 1_000_000;
            // grow until a piece takes about a second
            if (tookMs < 500 && piece < cfg.maxPiece()) piece = Math.min(cfg.maxPiece(), piece * 2);
        }
    }

    static double mbps(long bytes, long nanos) {
        return nanos <= 0 ? 0 : bytes * 8.0 / (nanos / 1e9) / 1_000_000;
    }
}
