package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.winx.core.L.tr;

/**
 * The whole test in order PING → DOWNLOAD → UPLOAD (SRS FR-N01). While downloading, a separate
 * connection keeps pinging: that is the ping under load used for the bufferbloat grade (FR-N10).
 */
public final class SpeedTest {

    public enum Phase {
        PING(tr("ПИНГ")), GAME(tr("ИГРА")), DOWNLOAD(tr("ЗАГРУЗКА")), UPLOAD(tr("ОТДАЧА"));

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Live updates for the screen. Called from background threads. */
    public interface Listener {
        void phase(Phase phase);

        void ping(double ms);

        /** Speed sample during download or upload; for GAME, one packet's delay in ms (negative: lost). */
        void speed(Phase phase, double seconds, double mbps);
    }

    /**
     * What to run. The plain launch uses {@link #DEFAULT}; the advanced launch builds its own.
     *
     * @param game null: no game traffic test
     */
    public record Config(int pings, ThroughputTest.Settings throughput, long loadedPingEveryMs,
                         boolean download, boolean upload, boolean bufferbloat, GameTest.Config game) {
        public static final Config DEFAULT = new Config(LatencyTest.COUNT, ThroughputTest.Settings.DEFAULT, 400,
                true, true, true, null);

        public Config(int pings, ThroughputTest.Settings throughput, long loadedPingEveryMs) {
            this(pings, throughput, loadedPingEveryMs, true, true, true, null);
        }

        /** Phases in the order they run. */
        public java.util.List<Phase> phases() {
            java.util.List<Phase> p = new ArrayList<>(List.of(Phase.PING));
            if (game != null) p.add(Phase.GAME);
            if (download) p.add(Phase.DOWNLOAD);
            if (upload) p.add(Phase.UPLOAD);
            return p;
        }
    }

    /** Graph samples per phase, kept alongside the stored result. */
    public record Outcome(NetResult result, List<double[]> downSamples, List<double[]> upSamples) {
        /** Samples of the last speed phase, for the graph after the test. */
        public List<double[]> lastSamples() {
            return !downSamples.isEmpty() ? downSamples : upSamples;
        }
    }

    private SpeedTest() {}

    public static Outcome run(SpeedTestBackend backend, Config cfg, String connection, String server,
                              CancellationToken t, Listener l) throws InterruptedException {
        l.phase(Phase.PING);
        LatencyTest.Result latency = LatencyTest.run(backend, cfg.pings(), t, l::ping);
        if (latency.failed()) {
            throw new IllegalStateException(tr("Сервер теста недоступен. Проверьте подключение."));
        }

        GameTest.Result game = null;
        if (cfg.game() != null) {
            l.phase(Phase.GAME);
            game = GameTest.run(backend, cfg.game(), t, (sec, ms) -> l.speed(Phase.GAME, sec, ms));
        }

        ThroughputTest.Result down = null;
        Double loadedMedian = null;
        if (cfg.download()) {
            l.phase(Phase.DOWNLOAD);
            List<Double> loaded = new ArrayList<>();
            AtomicBoolean pinging = new AtomicBoolean(cfg.bufferbloat());
            Thread pinger = new Thread(() -> {
                try (SpeedTestBackend b = backend.copy()) {
                    while (pinging.get() && !t.isCancelled()) {
                        try {
                            double ms = b.ping() / 1_000_000.0;
                            synchronized (loaded) {
                                loaded.add(ms);
                            }
                        } catch (java.io.IOException ignored) {
                            // a lost ping under load is itself a sign of bloat; the median ignores it
                        }
                        Thread.sleep(cfg.loadedPingEveryMs());
                    }
                } catch (InterruptedException ignored) {
                    // stopping
                }
            }, "speed-loaded-ping");
            pinger.setDaemon(true);
            if (cfg.bufferbloat()) pinger.start();
            try {
                down = ThroughputTest.run(backend, ThroughputTest.Direction.DOWNLOAD, cfg.throughput(), t,
                        (sec, mbps) -> l.speed(Phase.DOWNLOAD, sec, mbps));
            } finally {
                pinging.set(false);
                pinger.interrupt();
                if (cfg.bufferbloat()) pinger.join(2000);
            }
            // the first loaded pings may come before the line is busy: skip the ramp-up third
            synchronized (loaded) {
                List<Double> busy = loaded.subList(Math.min(loaded.size(), loaded.size() / 3), loaded.size());
                loadedMedian = busy.isEmpty() ? null : LatencyTest.median(busy);
            }
        }

        ThroughputTest.Result up = null;
        if (cfg.upload()) {
            l.phase(Phase.UPLOAD);
            up = ThroughputTest.run(backend, ThroughputTest.Direction.UPLOAD, cfg.throughput(), t,
                    (sec, mbps) -> l.speed(Phase.UPLOAD, sec, mbps));
        }

        NetResult r = new NetResult(Instant.now().toString(),
                down == null ? null : round1(down.mbps()), up == null ? null : round1(up.mbps()),
                round1(latency.medianMs()), round1(latency.jitterMs()), round1(latency.lossPct()),
                loadedMedian == null ? null : round1(loadedMedian), connection, server, game);
        return new Outcome(r, down == null ? List.of() : down.samples(), up == null ? List.of() : up.samples());
    }

    static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
