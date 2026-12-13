package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/**
 * Game traffic simulation (advanced launch): small packets at a fixed tick rate, like an online
 * game sends updates. Each packet is one HTTP request to the test server, so this measures how the
 * line copes with a steady stream: delay, its spread, late and lost packets.
 * <p>
 * Lost = no answer in {@value #TIMEOUT_MS} ms. Late = answered, but more than {@value #LATE_MS} ms
 * slower than usual (the median): in a game that is a visible stutter.
 * The first second opens connections and is not counted.
 */
public final class GameTest {

    public static final long TIMEOUT_MS = 2000;
    public static final double LATE_MS = 50;
    static final long WARMUP_MS = 1000;
    /** More packets than this waiting for an answer: the line is choking, the tick counts as lost. */
    static final int MAX_IN_FLIGHT = 256;

    /** What the game test sends. Values outside the limits are moved to the nearest allowed one. */
    public record Config(int tickRate, int packetBytes, boolean randomSize, int durationSec) {
        public static final Config DEFAULT = new Config(64, 1000, false, 10);

        public Config {
            tickRate = Math.max(1, Math.min(128, tickRate));
            packetBytes = Math.max(0, Math.min(64 * 1024, packetBytes));
            durationSec = Math.max(3, Math.min(60, durationSec));
        }

        /** Size of the next packet: fixed, or random between half and one and a half of it. */
        int nextSize(Random rnd) {
            if (!randomSize || packetBytes == 0) return packetBytes;
            return packetBytes / 2 + rnd.nextInt(packetBytes + 1);
        }
    }

    /**
     * @param sent     packets counted (after the warm-up)
     * @param p95Ms    95 of 100 packets came back faster than this
     */
    public record Result(int tickRate, int packetBytes, boolean randomSize, int sent, int lost, int late,
                         double medianMs, double jitterMs, double p95Ms) {
        public double lossPct() {
            return sent == 0 ? 100 : 100.0 * lost / sent;
        }

        public double latePct() {
            return sent == 0 ? 0 : 100.0 * late / sent;
        }
    }

    /** Live: one answered packet ({@code ms}) or a lost one ({@code ms < 0}). */
    public interface Listener {
        void packet(double seconds, double ms);
    }

    private GameTest() {}

    public static Result run(SpeedTestBackend backend, Config cfg, CancellationToken t, Listener l)
            throws InterruptedException {
        Random rnd = new Random();
        long total = WARMUP_MS * 1_000_000 + cfg.durationSec() * 1_000_000_000L;
        long interval = 1_000_000_000L / cfg.tickRate();
        long start = System.nanoTime();
        List<CompletableFuture<Long>> counted = new ArrayList<>();
        List<Long> sentAt = new ArrayList<>();
        int inFlight = 0;
        List<CompletableFuture<Long>> all = new ArrayList<>();
        try {
            for (long i = 0; ; i++) {
                long due = start + i * interval;
                if (due - start >= total) break;
                long wait = due - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                if (t.isCancelled()) throw new CancellationException("Cancelled by user");
                boolean warm = due - start >= WARMUP_MS * 1_000_000;
                inFlight = 0;
                for (CompletableFuture<Long> f : all) if (!f.isDone()) inFlight++;
                all.removeIf(CompletableFuture::isDone);
                CompletableFuture<Long> f;
                if (inFlight >= MAX_IN_FLIGHT) {
                    f = CompletableFuture.failedFuture(new java.io.IOException("too many packets in flight"));
                } else {
                    f = backend.probe(cfg.nextSize(rnd), TIMEOUT_MS);
                    all.add(f);
                }
                if (warm) {
                    double sec = (due - start - WARMUP_MS * 1_000_000) / 1e9;
                    f.whenComplete((ns, err) -> l.packet(sec, err == null ? ns / 1e6 : -1));
                    counted.add(f);
                    sentAt.add(due);
                }
            }
            // wait for the last answers
            long deadline = System.nanoTime() + (TIMEOUT_MS + 500) * 1_000_000;
            for (CompletableFuture<Long> f : counted) {
                long left = deadline - System.nanoTime();
                if (t.isCancelled()) throw new CancellationException("Cancelled by user");
                try {
                    f.get(Math.max(1, left), TimeUnit.NANOSECONDS);
                } catch (Exception ignored) {
                    // lost
                }
            }
        } finally {
            all.forEach(f -> f.cancel(true));
        }
        List<Double> answers = new ArrayList<>();
        int lost = 0;
        for (CompletableFuture<Long> f : counted) {
            Long ns = f.isDone() && !f.isCompletedExceptionally() ? f.getNow(null) : null;
            if (ns == null) lost++;
            else answers.add(ns / 1e6);
        }
        return compute(cfg, answers, lost);
    }

    /** Statistics from the answered packets in send order. */
    static Result compute(Config cfg, List<Double> answers, int lost) {
        int sent = answers.size() + lost;
        if (answers.isEmpty()) {
            return new Result(cfg.tickRate(), cfg.packetBytes(), cfg.randomSize(), sent, lost, 0, 0, 0, 0);
        }
        double median = LatencyTest.median(answers);
        int late = (int) answers.stream().filter(ms -> ms > median + LATE_MS).count();
        List<Double> sorted = new ArrayList<>(answers);
        sorted.sort(null);
        double p95 = sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(sorted.size() * 0.95) - 1));
        return new Result(cfg.tickRate(), cfg.packetBytes(), cfg.randomSize(), sent, lost, late,
                SpeedTest.round1(median), SpeedTest.round1(LatencyTest.jitter(answers)), SpeedTest.round1(p95));
    }
}
