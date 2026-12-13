package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import static com.winx.tools.network.logic.QualityRules.Rating.*;
import static com.winx.tools.network.logic.QualityRules.Use.*;
import static org.junit.jupiter.api.Assertions.*;

/** The speed test on a fake server: the numbers, the order of phases, errors and cancelling. */
class NetworkTest {

    /** Fake server: fixed ping, fixed speed per stream, no internet needed. */
    static final class FakeBackend implements SpeedTestBackend {
        final long pingNanos;
        final double bytesPerSecond;
        final boolean dead;
        final int[] pingCalls;

        FakeBackend(double pingMs, double mbpsPerStream, boolean dead, int[] pingCalls) {
            this.pingNanos = (long) (pingMs * 1_000_000);
            this.bytesPerSecond = mbpsPerStream * 1_000_000 / 8;
            this.dead = dead;
            this.pingCalls = pingCalls;
        }

        @Override public long ping() throws IOException {
            synchronized (pingCalls) { pingCalls[0]++; }
            if (dead) throw new IOException("no route");
            return pingNanos;
        }

        @Override public long download(long bytes, LongConsumer received, BooleanSupplier stop) throws IOException, InterruptedException {
            return transfer(bytes, received, stop);
        }

        @Override public long upload(long bytes, LongConsumer sent, BooleanSupplier stop) throws IOException, InterruptedException {
            return transfer(bytes, sent, stop);
        }

        private long transfer(long bytes, LongConsumer out, BooleanSupplier stop) throws IOException, InterruptedException {
            if (dead) throw new IOException("no route");
            // paced by the clock, not by sleeps per piece: Windows rounds short sleeps up to its timer step
            long chunk = 16 * 1024;
            long done = 0;
            long start = System.nanoTime();
            while (done < bytes && !stop.getAsBoolean()) {
                long n = Math.min(chunk, bytes - done);
                long due = start + (long) ((done + n) * 1e9 / bytesPerSecond);
                long wait = due - System.nanoTime();
                if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                done += n;
                out.accept(n);
            }
            return done;
        }

        @Override public SpeedTestBackend copy() { return this; }

        /** Answers after the ping time; every {@code loseEvery}-th packet never comes back. */
        int loseEvery = 0;
        final java.util.concurrent.atomic.AtomicInteger probes = new java.util.concurrent.atomic.AtomicInteger();

        @Override public java.util.concurrent.CompletableFuture<Long> probe(int bytes, long timeoutMs) {
            int n = probes.incrementAndGet();
            var f = new java.util.concurrent.CompletableFuture<Long>();
            if (loseEvery > 0 && n % loseEvery == 0) return f.orTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            java.util.concurrent.CompletableFuture.delayedExecutor(pingNanos, java.util.concurrent.TimeUnit.NANOSECONDS)
                    .execute(() -> f.complete(pingNanos));
            return f;
        }
    }

    static final ThroughputTest.Settings FAST = new ThroughputTest.Settings(2, 1600, 400, 100, 32 * 1024, 4L * 1024 * 1024);
    static final SpeedTest.Config FAST_CFG = new SpeedTest.Config(5, FAST, 50);

    // ------------------------------------------------------------ statistics

    @Test
    void medianJitterAndLoss() {
        LatencyTest.Result r = LatencyTest.compute(List.of(10.0, 30.0, 20.0, 40.0), 1);
        assertEquals(25.0, r.medianMs());
        assertEquals((20 + 10 + 20) / 3.0, r.jitterMs(), 1e-9);
        assertEquals(20.0, r.lossPct(), 1e-9);
        assertEquals(20.0, LatencyTest.median(List.of(30.0, 10.0, 20.0)));
        assertEquals(0, LatencyTest.jitter(List.of(5.0)));
        LatencyTest.Result none = LatencyTest.compute(List.of(), 20);
        assertTrue(none.failed());
        assertEquals(100.0, none.lossPct());
    }

    @Test
    void qualityRulesFollowTheSrsTable() {
        assertEquals(EXCELLENT, QualityRules.rate(GAMES, 0, 0, 18, 2, 0));
        assertEquals(GOOD, QualityRules.rate(GAMES, 0, 0, 30, 2, 0));       // 30 is not < 30
        assertEquals(GOOD, QualityRules.rate(GAMES, 0, 0, 18, 2, 0.5));
        assertEquals(BAD, QualityRules.rate(GAMES, 0, 0, 70, 2, 0));
        assertEquals(BAD, QualityRules.rate(GAMES, 0, 0, 20, 15, 0));
        assertEquals(EXCELLENT, QualityRules.rate(CALLS, 10, 5, 0, 9, 0));
        assertEquals(GOOD, QualityRules.rate(CALLS, 3, 1.5, 0, 29, 0));
        assertEquals(BAD, QualityRules.rate(CALLS, 3, 1.4, 0, 1, 0));
        assertEquals(EXCELLENT, QualityRules.rate(STREAMING_4K, 50, 0, 0, 0, 0));
        assertEquals(GOOD, QualityRules.rate(STREAMING_4K, 25, 0, 0, 0, 0));
        assertEquals(BAD, QualityRules.rate(STREAMING_4K, 24.9, 0, 0, 0, 0));
        assertEquals(EXCELLENT, QualityRules.rate(STREAM_UPLOAD, 0, 20, 0, 0, 0));
        assertEquals(GOOD, QualityRules.rate(STREAM_UPLOAD, 0, 8, 0, 0, 0));
        assertEquals(BAD, QualityRules.rate(STREAM_UPLOAD, 0, 7.9, 0, 0, 0));
    }

    @Test
    void bufferbloatGrades() {
        assertEquals("A", QualityRules.bufferbloat(20, 10));   // lower under load: no bloat
        assertEquals("A", QualityRules.bufferbloat(20, 49));
        assertEquals("B", QualityRules.bufferbloat(20, 50));
        assertEquals("C", QualityRules.bufferbloat(20, 150));
        assertEquals("D", QualityRules.bufferbloat(20, 300));
        assertEquals("F", QualityRules.bufferbloat(20, 500));
        for (String g : List.of("A", "B", "C", "D", "F")) assertFalse(QualityRules.bufferbloatText(g).isBlank());
    }

    @Test
    void connectionTypeFromAdapter() {
        assertEquals("Wi-Fi", ConnectionType.classify(71, "Intel Wi-Fi 6E AX211"));
        assertEquals("Wi-Fi", ConnectionType.classify(6, "Realtek Wireless LAN"));
        assertEquals("Ethernet", ConnectionType.classify(6, "Realtek PCIe GbE"));
        assertEquals("", ConnectionType.classify(24, "Loopback"));
    }

    // ------------------------------------------------------------ fake server

    @Test
    void throughputMeasuresTheFakeSpeed() throws Exception {
        List<double[]> live = new ArrayList<>();
        // 2 streams × 8 Mbps = 16 Mbps
        ThroughputTest.Result r = ThroughputTest.run(new FakeBackend(10, 8, false, new int[1]),
                ThroughputTest.Direction.DOWNLOAD, FAST, new CancellationToken(), (s, m) -> live.add(new double[]{s, m}));
        assertEquals(16, r.mbps(), 4, "measured " + r.mbps());
        assertTrue(live.size() >= 10, "about one sample per 100 ms");
        assertEquals(live.size(), r.samples().size());
    }

    @Test
    void fullTestRunsPhasesInOrder() throws Exception {
        List<String> events = new ArrayList<>();
        int[] pings = new int[1];
        SpeedTest.Outcome o = SpeedTest.run(new FakeBackend(12, 5, false, pings), FAST_CFG, "Wi-Fi", "fake",
                new CancellationToken(), new SpeedTest.Listener() {
                    @Override public void phase(SpeedTest.Phase p) { events.add(p.name()); }
                    @Override public void ping(double ms) { events.add("ping"); }
                    @Override public void speed(SpeedTest.Phase p, double s, double m) {}
                });
        assertEquals(List.of("PING", "ping", "ping", "ping", "ping", "ping", "DOWNLOAD", "UPLOAD"), events);
        NetResult r = o.result();
        assertEquals(12.0, r.pingMs());
        assertEquals(0.0, r.jitterMs());
        assertEquals(0.0, r.lossPct());
        assertEquals(10, r.downMbps(), 3);
        assertEquals(10, r.upMbps(), 3);
        assertNotNull(r.loadedPingMs(), "ping under load measured during download");
        assertEquals("A", r.bufferbloat());
        assertEquals("Wi-Fi", r.connection());
        assertFalse(o.downSamples().isEmpty());
        assertFalse(o.upSamples().isEmpty());
        assertTrue(pings[0] > 6, "warm-up ping + 5 pings + loaded pings");
    }

    @Test
    void deadServerGivesAClearErrorQuickly() {
        long start = System.nanoTime();
        IllegalStateException e = assertThrows(IllegalStateException.class, () ->
                SpeedTest.run(new FakeBackend(0, 0, true, new int[1]), FAST_CFG, "", "fake", new CancellationToken(),
                        new SpeedTest.Listener() {
                            @Override public void phase(SpeedTest.Phase p) {}
                            @Override public void ping(double ms) {}
                            @Override public void speed(SpeedTest.Phase p, double s, double m) {}
                        }));
        assertTrue(e.getMessage().contains("Сервер теста недоступен"));
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000);
    }

    @Test
    void cancelStopsWithinASecond() throws Exception {
        CancellationToken t = new CancellationToken();
        ThroughputTest.Settings longRun = new ThroughputTest.Settings(2, 20_000, 400, 100, 32 * 1024, 4L * 1024 * 1024);
        Thread canceller = new Thread(() -> {
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            t.cancel();
        });
        canceller.start();
        long start = System.nanoTime();
        assertThrows(CancellationException.class, () -> ThroughputTest.run(new FakeBackend(5, 4, false, new int[1]),
                ThroughputTest.Direction.UPLOAD, longRun, t, (s, m) -> {}));
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertTrue(ms < 1500, "stopped after " + ms + " ms");
    }

    @Test
    void unreachableRealServerFailsFast() {
        // port 1 on this machine: connection refused at once, no internet involved
        try (CloudflareBackend b = new CloudflareBackend("http://127.0.0.1:1")) {
            long start = System.nanoTime();
            assertThrows(IOException.class, b::ping);
            assertTrue((System.nanoTime() - start) / 1_000_000 < 5000);
        }
    }

    // ------------------------------------------------------------ advanced launch

    @Test
    void gameTestCountsPacketsAndLosses() throws Exception {
        FakeBackend b = new FakeBackend(20, 1, false, new int[1]);
        b.loseEvery = 10;
        List<Double> live = java.util.Collections.synchronizedList(new ArrayList<>());
        GameTest.Result r = GameTest.run(b, new GameTest.Config(50, 500, true, 3), new CancellationToken(),
                (sec, ms) -> live.add(ms));
        assertEquals(150, r.sent(), 3, "50 Hz × 3 s after the warm-up");
        assertEquals(10, r.lossPct(), 2.5);
        assertEquals(20, r.medianMs(), 15);
        assertEquals(50, r.tickRate());
        assertTrue(r.randomSize());
        assertEquals(r.sent(), live.size(), "every counted packet reported live");
        assertTrue(live.stream().anyMatch(ms -> ms < 0), "lost packets reported as negative");
    }

    @Test
    void gameStatisticsLateAndP95() {
        List<Double> answers = new ArrayList<>();
        for (int i = 0; i < 18; i++) answers.add(20.0);
        answers.add(90.0);   // late: 70 ms over the median of 20
        answers.add(60.0);   // 40 over: not late
        GameTest.Result r = GameTest.compute(GameTest.Config.DEFAULT, answers, 5);
        assertEquals(25, r.sent());
        assertEquals(1, r.late());
        assertEquals(20.0, r.lossPct(), 1e-9);
        assertEquals(20.0, r.medianMs());
        assertEquals(60.0, r.p95Ms());
        assertEquals(4.0, r.latePct(), 1e-9);
    }

    @Test
    void gameConfigLimitsAndRandomSizes() {
        GameTest.Config c = new GameTest.Config(500, -5, true, 1000);
        assertEquals(128, c.tickRate());
        assertEquals(0, c.packetBytes());
        assertEquals(60, c.durationSec());
        GameTest.Config r = new GameTest.Config(64, 1000, true, 10);
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < 200; i++) {
            int n = r.nextSize(rnd);
            assertTrue(n >= 500 && n <= 1500, "size " + n);
        }
        assertEquals(1000, new GameTest.Config(64, 1000, false, 10).nextSize(rnd));
    }

    @Test
    void advancedLaunchRunsOnlyChosenPhases() throws Exception {
        List<String> events = new ArrayList<>();
        SpeedTest.Config cfg = new SpeedTest.Config(5, FAST, 50, false, true, true, new GameTest.Config(20, 100, false, 3));
        assertEquals(List.of(SpeedTest.Phase.PING, SpeedTest.Phase.GAME, SpeedTest.Phase.UPLOAD), cfg.phases());
        SpeedTest.Outcome o = SpeedTest.run(new FakeBackend(15, 5, false, new int[1]), cfg, "", "fake", new CancellationToken(),
                new SpeedTest.Listener() {
                    @Override public void phase(SpeedTest.Phase p) { events.add(p.name()); }
                    @Override public void ping(double ms) {}
                    @Override public void speed(SpeedTest.Phase p, double s, double m) {}
                });
        assertEquals(List.of("PING", "GAME", "UPLOAD"), events);
        NetResult r = o.result();
        assertNull(r.downMbps());
        assertNotNull(r.upMbps());
        assertNull(r.loadedPingMs(), "no bufferbloat without download");
        assertNotNull(r.game());
        assertEquals(60, r.game().sent(), 2);
        assertNull(r.rate(QualityRules.Use.STREAMING_4K), "4K needs the download");
        assertNull(r.rate(QualityRules.Use.CALLS));
        assertNotNull(r.rate(QualityRules.Use.STREAM_UPLOAD));
        assertNotNull(r.rate(QualityRules.Use.GAMES));
        assertEquals(o.upSamples(), o.lastSamples());
    }

    @Test
    void gamesAreJudgedByTheGameTestWhenItRan() {
        GameTest.Result lossy = new GameTest.Result(64, 1000, false, 640, 32, 0, 20, 2, 25);
        NetResult withGame = new NetResult("t", 100.0, 50.0, 20, 2, 0, null, "", "s", lossy);
        NetResult plain = new NetResult("t", 100.0, 50.0, 20, 2, 0, null, "", "s", null);
        assertEquals(EXCELLENT, plain.rate(GAMES));
        assertEquals(BAD, withGame.rate(GAMES), "5 % lost packets in the game test");
    }

    // ------------------------------------------------------------ history

    @Test
    void historyKeepsOtherToolsAndNewestFirst(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("history.json");
        Files.writeString(file, "{\"cleaner\":[{\"time\":\"2026-12-10T10:00:00Z\",\"freedBytes\":5}]}");
        NetHistory h = new NetHistory(file);
        assertTrue(h.latest().isEmpty());
        h.add(new NetResult("2026-12-11T10:00:00Z", 90.0, 40.0, 18, 2, 0, 25.0, "Ethernet", "s"));
        h.add(new NetResult("2026-12-11T11:00:00Z", 50.0, 20.0, 30, 5, 0, null, "", "s"));
        assertEquals(2, h.all().size());
        assertEquals("2026-12-11T11:00:00Z", h.latest().orElseThrow().time());
        assertNull(h.latest().orElseThrow().loadedPingMs());
        assertEquals(List.of("2026-12-11T11:00:00Z", "2026-12-11T10:00:00Z"), h.latest(10).stream().map(NetResult::time).toList());
        assertTrue(Files.readString(file).contains("\"cleaner\""), "cleaner history untouched");
    }
}
