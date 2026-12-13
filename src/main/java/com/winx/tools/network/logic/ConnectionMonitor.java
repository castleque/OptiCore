package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Pings the internet and the router once a second for minutes, to catch what a single test
 * misses: short drops and lag spikes. A drop is two or more seconds in a row without an answer.
 */
public final class ConnectionMonitor {

    public static final int TIMEOUT_MS = 2000;
    /** Seconds in a row without an answer that count as a drop. */
    public static final int OUTAGE_SECONDS = 2;

    /** @param netMs null: the internet did not answer; @param routerMs null: no answer or no router */
    public record Sample(double sec, Double netMs, Double routerMs) {}

    /** @param routerToo the router was silent too: the drop was at home, not at the provider (if the router answers pings at all) */
    public record Outage(double startSec, double lengthSec, boolean routerToo) {}

    /** @param routerLossPct null when the router is unknown or ignores pings: then nobody can be blamed for a drop */
    public record Result(String time, double durationSec, int sent, int lost, double lossPct, Double medianMs, Double p95Ms,
                         Double maxMs, int spikes, List<Outage> outages, Double routerLossPct, String connection,
                         boolean stoppedByUser) {
        public double longestOutageSec() {
            return outages.stream().mapToDouble(Outage::lengthSec).max().orElse(0);
        }
    }

    public interface Listener {
        void sample(Sample s);
    }

    private ConnectionMonitor() {}

    /** @param durationSec 0 = until stopped. A stop by the user ends the run normally. */
    public static Result run(SpeedTestBackend backend, String gateway, int durationSec, String connection,
                             CancellationToken t, Listener listener) throws InterruptedException {
        InetAddress router = null;
        try {
            if (gateway != null) router = InetAddress.getByName(gateway);
        } catch (java.io.IOException ignored) {
            // no router pings
        }
        try {
            backend.ping(); // opens the connection
        } catch (java.io.IOException ignored) {
            // the first sample will show it
        }
        List<Sample> samples = new ArrayList<>();
        ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
            Thread th = new Thread(r, "router-ping");
            th.setDaemon(true);
            return th;
        });
        long start = System.nanoTime();
        boolean byUser = false;
        try {
            for (int i = 1; durationSec <= 0 || i <= durationSec; i++) {
                long due = start + i * 1_000_000_000L;
                while (System.nanoTime() < due && !t.isCancelled()) Thread.sleep(50);
                if (t.isCancelled()) {
                    byUser = true;
                    break;
                }
                final InetAddress r = router;
                CompletableFuture<Double> rf = r == null ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.supplyAsync(() -> LocalNet.ping(r, 1000), pool);
                Double net;
                try {
                    net = backend.probe(0, TIMEOUT_MS).get(TIMEOUT_MS + 500, TimeUnit.MILLISECONDS) / 1_000_000.0;
                } catch (Exception e) {
                    if (e instanceof InterruptedException ie) throw ie;
                    net = null;
                }
                Double rt;
                try {
                    rt = rf.get(1500, TimeUnit.MILLISECONDS);
                } catch (Exception e) {
                    if (e instanceof InterruptedException ie) throw ie;
                    rt = null;
                }
                Sample s = new Sample((System.nanoTime() - start) / 1e9, net, rt);
                samples.add(s);
                listener.sample(s);
                // a probe that timed out took 2 s: the schedule moves on instead of firing twice
                long late = System.nanoTime() - (start + (i + 1) * 1_000_000_000L);
                if (late > 0) start += late;
            }
        } finally {
            pool.shutdownNow();
        }
        return summarize(samples, router != null, connection, byUser);
    }

    /**
     * The router never answered although the internet did: it ignores pings, so it cannot tell
     * whose fault a drop is.
     */
    static boolean ignoresPings(List<Sample> samples) {
        return samples.stream().allMatch(s -> s.routerMs() == null) && samples.stream().anyMatch(s -> s.netMs() != null);
    }

    /** Counts losses, jumps and breaks, and decides whether the router or the provider is to blame. */
    public static Result summarize(List<Sample> samples, boolean routerFound, String connection, boolean byUser) {
        boolean hadRouter = routerFound && !ignoresPings(samples);
        List<Double> answers = new ArrayList<>();
        int lost = 0;
        int routerLost = 0;
        for (Sample s : samples) {
            if (s.netMs() == null) lost++;
            else answers.add(s.netMs());
            if (s.routerMs() == null) routerLost++;
        }
        Double median = answers.isEmpty() ? null : LatencyTest.median(answers);
        Double p95 = null;
        Double max = null;
        int spikes = 0;
        if (!answers.isEmpty()) {
            List<Double> sorted = new ArrayList<>(answers);
            sorted.sort(null);
            p95 = sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(sorted.size() * 0.95) - 1));
            max = sorted.get(sorted.size() - 1);
            Spikes tracker = new Spikes();
            for (double a : answers) if (tracker.offer(a)) spikes++;
        }
        List<Outage> outages = new ArrayList<>();
        int i = 0;
        while (i < samples.size()) {
            if (samples.get(i).netMs() != null) {
                i++;
                continue;
            }
            int j = i;
            boolean routerToo = true;
            while (j < samples.size() && samples.get(j).netMs() == null) {
                if (samples.get(j).routerMs() != null) routerToo = false;
                j++;
            }
            if (j - i >= OUTAGE_SECONDS) {
                double from = i == 0 ? 0 : samples.get(i - 1).sec();
                double to = j < samples.size() ? samples.get(j).sec() : samples.get(j - 1).sec();
                outages.add(new Outage(from, Math.max(j - i, to - from), hadRouter && routerToo));
            }
            i = j;
        }
        int n = samples.size();
        double duration = n == 0 ? 0 : samples.get(n - 1).sec();
        return new Result(Instant.now().toString(), duration, n, lost, n == 0 ? 0 : 100.0 * lost / n, median, p95, max,
                spikes, List.copyOf(outages), hadRouter && n > 0 ? 100.0 * routerLost / n : null, connection, byUser);
    }

    /**
     * Counts spikes the same way live and in the summary: each answer is compared with the usual
     * ping of the answers before it, once there are {@link #WARM_UP} of them.
     */
    public static final class Spikes {
        public static final int WARM_UP = 10;
        private final List<Double> sorted = new ArrayList<>();

        /** Adds an answer; true when it is a spike. */
        public boolean offer(double ms) {
            boolean spike = sorted.size() >= WARM_UP && ms > spikeLimit(median());
            int at = java.util.Collections.binarySearch(sorted, ms);
            sorted.add(at < 0 ? -at - 1 : at, ms);
            return spike;
        }

        /** Usual ping so far; 0 before the first answer. */
        public double median() {
            int n = sorted.size();
            if (n == 0) return 0;
            return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
        }
    }

    /** A spike: well above the usual ping, by both ratio and milliseconds. */
    public static double spikeLimit(double medianMs) {
        return Math.max(medianMs * 2, medianMs + 80);
    }
}
