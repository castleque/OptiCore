package com.winx.tools.benchmark.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

import static com.winx.core.L.tr;

/**
 * Sustained load on what the user picked — CPU, memory, disk, alone or together — for a set time or
 * until stopped. Shows how speed holds over time (a drop means overheating and throttling) and
 * checks results: a CPU job that gives a different answer, or memory that does not read back what
 * was written, is an error — a sign of an unstable overclock, bad memory or overheating.
 * Stopping is a normal end: the result is still returned.
 */
public final class StressTest {

    /**
     * @param cpuTask     one job, or null for all four in turn
     * @param ramMb       memory to fill and check over and over
     * @param diskWrite   false: write the file once, then only read it (spares an SSD's write life)
     * @param durationSec 0: until stopped
     * @param stopOnError end at the first wrong answer: one is enough to know the PC is not stable
     */
    public record Config(boolean cpu, int cpuThreads, CpuTask cpuTask, boolean ram, int ramMb,
                         boolean disk, String diskRoot, long diskFileBytes, boolean diskWrite, int durationSec,
                         boolean stopOnError) {

        public Config(boolean cpu, int cpuThreads, CpuTask cpuTask, boolean ram, int ramMb,
                      boolean disk, String diskRoot, long diskFileBytes, boolean diskWrite, int durationSec) {
            this(cpu, cpuThreads, cpuTask, ram, ramMb, disk, diskRoot, diskFileBytes, diskWrite, durationSec, false);
        }

        public boolean anything() {
            return cpu || ram || disk;
        }
    }

    /** One second of the test. Speeds are null for parts that are not loaded. */
    public record Sample(double sec, Double cpuPoints, Double ramGBps, Double diskMBps, Telemetry.Reading telemetry, long errors) {}

    public interface Listener {
        void sample(Sample s);

        void log(String line);
    }

    /**
     * @param cpuStart  CPU points in the first 15 seconds (after warm-up)
     * @param cpuEnd    in the last 15 seconds
     * @param stoppedByUser true when [ ОСТАНОВИТЬ ] ended it
     */
    public record Result(String time, double seconds, String what, Double cpuAvg, Double cpuStart, Double cpuEnd,
                         Double ramAvgGBps, Double diskAvgMBps, Double maxTempC, Double minFreqMhz, Double maxFreqMhz,
                         long cpuErrors, long ramErrors, boolean stoppedByUser, String problem) {

        /** CPU speed change from the start to the end, %; negative = slower (throttling). */
        public Double cpuDropPct() {
            if (cpuStart == null || cpuEnd == null || cpuStart <= 0) return null;
            return (cpuEnd - cpuStart) / cpuStart * 100;
        }
    }

    static final double WINDOW_SEC = 15;

    private StressTest() {}

    public static Result run(Config cfg, CancellationToken t, Listener l) throws InterruptedException {
        AtomicBoolean stop = new AtomicBoolean();
        List<Thread> threads = new ArrayList<>();
        AtomicReference<String> problem = new AtomicReference<>();
        CancellationToken diskStop = new CancellationToken(); // cancelled together with stop

        // ---- CPU: work in "reference work units", so mixed jobs add up on one scale
        LongAdder cpuMilliUnits = new LongAdder();
        LongAdder cpuErrors = new LongAdder();
        if (cpu(cfg)) {
            List<CpuTask> tasks = cfg.cpuTask() == null ? List.of(CpuTask.values()) : List.of(cfg.cpuTask());
            long[] expected = new long[CpuTask.values().length];
            for (CpuTask task : tasks) expected[task.ordinal()] = task.worker().op();
            for (int i = 0; i < cfg.cpuThreads(); i++) {
                int offset = i;
                threads.add(start("stress-cpu-" + i, () -> {
                    CpuTask.Worker[] workers = new CpuTask.Worker[tasks.size()];
                    for (int k = 0; k < tasks.size(); k++) workers[k] = tasks.get(k).worker();
                    long n = offset;
                    while (!stop.get()) {
                        int k = (int) (n++ / 4 % tasks.size()); // a few ops of each job in turn
                        CpuTask task = tasks.get(k);
                        if (workers[k].op() != expected[task.ordinal()]) {
                            cpuErrors.increment();
                            l.log(tr("[ ERR ] {0}: неверный результат вычисления", task.title()));
                        }
                        cpuMilliUnits.add(Math.round(task.rate(1, 1_000_000_000L)
                                / BenchmarkReference.CPU_TASK_SINGLE.get(task) * 1_000_000));
                    }
                }));
            }
        }

        // ---- RAM: write a pattern, read it back, again and again
        AtomicLong ramBytes = new AtomicLong();
        LongAdder ramErrors = new LongAdder();
        if (cfg.ram()) {
            threads.add(start("stress-ram", () -> {
                List<long[]> chunks = new ArrayList<>();
                int chunkLongs = 4 * 1024 * 1024; // 32 MB
                try {
                    for (long mb = 0; mb < cfg.ramMb() && !stop.get(); mb += 32) chunks.add(new long[chunkLongs]);
                } catch (OutOfMemoryError e) {
                    problem.compareAndSet(null, tr("занято только {0} MB памяти из {1}", chunks.size() * 32, cfg.ramMb()));
                }
                l.log(tr("[ OK ] Занято памяти: {0} MB", chunks.size() * 32));
                long pass = 0;
                while (!stop.get()) {
                    long seed = 0x9E3779B97F4A7C15L * ++pass;
                    for (long[] c : chunks) {
                        if (stop.get()) break;
                        for (int i = 0; i < c.length; i++) c[i] = seed ^ i;
                        long bad = 0;
                        for (int i = 0; i < c.length; i++) if (c[i] != (seed ^ i)) bad++;
                        if (bad > 0) {
                            ramErrors.add(bad);
                            l.log(tr("[ ERR ] Память: {0} значений прочитано не так, как записано", bad));
                        }
                        ramBytes.addAndGet(2L * c.length * 8);
                    }
                }
                chunks.clear();
            }));
        }

        // ---- DISK
        AtomicLong diskBytes = new AtomicLong();
        if (cfg.disk()) {
            threads.add(start("stress-disk", () -> {
                Path dir = DiskBench.folderFor(cfg.diskRoot());
                if (!DiskBench.enoughSpace(dir, cfg.diskFileBytes())) {
                    problem.compareAndSet(null, tr("мало места на {0} для нагрузки диска", cfg.diskRoot()));
                    l.log(tr("[ -- ] Диск пропущен: мало места"));
                    return;
                }
                try (DiskBench d = new DiskBench(dir, cfg.diskFileBytes())) {
                    long size = cfg.diskFileBytes() / DiskBench.MB * DiskBench.MB;
                    double[] last = {0};
                    java.util.function.DoubleConsumer count = f -> {
                        diskBytes.addAndGet(Math.round((f - last[0]) * size));
                        last[0] = f;
                    };
                    d.write(diskStop, count);
                    while (!stop.get()) {
                        last[0] = 0;
                        if (cfg.diskWrite()) d.write(diskStop, count);
                        last[0] = 0;
                        d.read(diskStop, count);
                    }
                } catch (java.util.concurrent.CancellationException ignored) {
                    // stopped
                } catch (IOException e) {
                    problem.compareAndSet(null, tr("ошибка диска: {0}", e.getMessage()));
                    l.log(tr("[ ERR ] Диск: {0}", e.getMessage()));
                }
            }));
        }

        // ---- monitor, once a second
        Telemetry tele = new Telemetry();
        List<Sample> samples = new ArrayList<>();
        long start = System.nanoTime();
        long prevCpu = 0;
        long prevRam = 0;
        long prevDisk = 0;
        long prevTime = start;
        boolean byUser = false;
        try {
            while (true) {
                // a sample a second, but a stop is noticed within 0.1 s
                long due = prevTime + 1_000_000_000L;
                while (System.nanoTime() < due && !t.isCancelled()) Thread.sleep(100);
                if (t.isCancelled()) {
                    byUser = true;
                    break;
                }
                long now = System.nanoTime();
                double dt = (now - prevTime) / 1e9;
                double sec = (now - start) / 1e9;
                long c = cpuMilliUnits.sum();
                long r = ramBytes.get();
                long d = diskBytes.get();
                Double cpuPts = cpu(cfg) ? (c - prevCpu) / 1e6 / dt * 1000 / BenchmarkReference.MULTI_FACTOR : null;
                Sample s = new Sample(sec, cpuPts, cfg.ram() ? (r - prevRam) / dt / 1e9 : null,
                        cfg.disk() ? (d - prevDisk) / dt / DiskBench.MB : null, tele.read(), cpuErrors.sum() + ramErrors.sum());
                samples.add(s);
                l.sample(s);
                prevCpu = c;
                prevRam = r;
                prevDisk = d;
                prevTime = now;
                if (t.isCancelled()) {
                    byUser = true;
                    break;
                }
                if (cfg.durationSec() > 0 && sec >= cfg.durationSec()) break;
                if (cfg.stopOnError() && cpuErrors.sum() + ramErrors.sum() > 0) {
                    problem.compareAndSet(null, tr("остановлено на первой ошибке: компьютер работает нестабильно"));
                    l.log(tr("[ !! ] Найдена ошибка — нагрузка остановлена автоматически"));
                    break;
                }
                if (threads.stream().noneMatch(Thread::isAlive)) break; // everything failed
            }
        } finally {
            long stopAt = System.nanoTime();
            stop.set(true);
            diskStop.cancel();
            for (Thread th : threads) th.join(3000);
            AppLog.info("Stress stopped in " + (System.nanoTime() - stopAt) / 1_000_000 + " ms");
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        return summarize(cfg, samples, seconds, cpuErrors.sum(), ramErrors.sum(), byUser, problem.get());
    }

    static Result summarize(Config cfg, List<Sample> samples, double seconds, long cpuErrors, long ramErrors,
                            boolean byUser, String problem) {
        // the first 3 seconds start threads and fill memory: not counted
        List<Sample> steady = samples.stream().filter(s -> s.sec() > 3).toList();
        if (steady.isEmpty()) steady = samples;
        Double cpuAvg = avg(steady, Sample::cpuPoints);
        double last = steady.isEmpty() ? 0 : steady.get(steady.size() - 1).sec();
        double first = steady.isEmpty() ? 0 : steady.get(0).sec();
        Double cpuStart = null;
        Double cpuEnd = null;
        if (cpuAvg != null && last - first >= 2 * WINDOW_SEC) {
            double f = first;
            cpuStart = avg(steady.stream().filter(s -> s.sec() <= f + WINDOW_SEC).toList(), Sample::cpuPoints);
            cpuEnd = avg(steady.stream().filter(s -> s.sec() > last - WINDOW_SEC).toList(), Sample::cpuPoints);
        }
        Double maxTemp = samples.stream().map(s -> s.telemetry().tempC()).filter(java.util.Objects::nonNull)
                .max(Double::compare).orElse(null);
        Double minF = steady.stream().map(s -> s.telemetry().freqMhz()).filter(f -> f > 0).min(Double::compare).orElse(null);
        Double maxF = steady.stream().map(s -> s.telemetry().freqMhz()).filter(f -> f > 0).max(Double::compare).orElse(null);
        return new Result(java.time.Instant.now().toString(), Math.round(seconds * 10) / 10.0, describe(cfg),
                round(cpuAvg), round(cpuStart), round(cpuEnd), round(avg(steady, Sample::ramGBps)),
                round(avg(steady, Sample::diskMBps)), maxTemp, minF == null ? null : (double) Math.round(minF),
                maxF == null ? null : (double) Math.round(maxF), cpuErrors, ramErrors, byUser, problem);
    }

    /** "CPU · 16 потоков · смешанная + RAM 4096 MB + ДИСК C:\ (чтение)". */
    public static String describe(Config cfg) {
        List<String> p = new ArrayList<>();
        if (cpu(cfg)) p.add("CPU · " + cfg.cpuThreads() + " " + threadsWord(cfg.cpuThreads()) + " · "
                + (cfg.cpuTask() == null ? tr("все задачи") : cfg.cpuTask().title()));
        if (cfg.ram()) p.add("RAM " + cfg.ramMb() + " MB");
        if (cfg.disk()) p.add(tr("ДИСК {0}{1}", cfg.diskRoot(), cfg.diskWrite() ? tr(" (запись и чтение)") : tr(" (чтение)")));
        return String.join(" + ", p);
    }

    static String threadsWord(int n) {
        return com.winx.core.L.plural(n, tr("поток"), tr("потока"), tr("потоков"));
    }

    private static boolean cpu(Config cfg) {
        return cfg.cpu() && cfg.cpuThreads() > 0;
    }

    /** Average of the samples that have the value, or null when none has. */
    private static Double avg(List<Sample> list, java.util.function.Function<Sample, Double> f) {
        double sum = 0;
        int n = 0;
        for (Sample s : list) {
            Double v = f.apply(s);
            if (v != null) {
                sum += v;
                n++;
            }
        }
        return n == 0 ? null : sum / n;
    }

    private static Double round(Double v) {
        return v == null ? null : Math.round(v * 10) / 10.0;
    }

    /** Starts a background thread that writes its failure to the log instead of dying silently. */
    private static Thread start(String name, Runnable r) {
        Thread th = new Thread(() -> {
            try {
                r.run();
            } catch (Throwable e) {
                AppLog.error("Stress thread " + name + " failed", e);
            }
        }, name);
        th.setDaemon(true);
        th.start();
        return th;
    }
}
