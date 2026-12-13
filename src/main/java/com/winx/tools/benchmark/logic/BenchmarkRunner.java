package com.winx.tools.benchmark.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.winx.core.L.tr;

/** Runs the chosen tests: JVM warm-up, N repeats, median, progress and cancel (SRS FR-B03, FR-B07). */
public final class BenchmarkRunner {

    /**
     * @param tests     what to run
     * @param threads   threads of the multi-core test
     * @param diskRoot  drive to test, e.g. "C:\"
     * @param fileBytes size of the disk test file
     * @param repeats   runs per test; the median counts
     * @param cooldownSec pause before the all-core test and after the CPU block, so heat from one test
     *                    does not lower the next; 0 = none
     */
    public record Options(String mode, Set<BenchTest> tests, int threads, String diskRoot, long fileBytes, int repeats,
                          long warmupMs, long cpuMsPerTask, long ramMs, long randomMs, int cooldownSec) {

        public Options(String mode, Set<BenchTest> tests, int threads, String diskRoot, long fileBytes, int repeats,
                       long warmupMs, long cpuMsPerTask, long ramMs, long randomMs) {
            this(mode, tests, threads, diskRoot, fileBytes, repeats, warmupMs, cpuMsPerTask, ramMs, randomMs, 0);
        }

        public static Options full(Set<BenchTest> tests, int threads, String diskRoot, long fileBytes, String mode) {
            return new Options(mode, tests, threads, diskRoot, fileBytes, 3, 2000, 500, 700, 1500);
        }

        /** One run each, a small file, shorter phases: about 15 seconds. */
        public static Options quick(Set<BenchTest> tests, int threads, String diskRoot) {
            return new Options(tr("БЫСТРЫЙ"), tests, threads, diskRoot, 256 * DiskBench.MB, 1, 1000, 400, 600, 1000);
        }

        public Options withCooldown(int sec) {
            return new Options(mode, tests, threads, diskRoot, fileBytes, repeats, warmupMs, cpuMsPerTask, ramMs, randomMs, sec);
        }

        /** Pauses that happen in this run, in seconds. */
        int pauses() {
            if (cooldownSec <= 0) return 0;
            boolean single = tests.contains(BenchTest.CPU_SINGLE);
            boolean multi = tests.contains(BenchTest.CPU_MULTI);
            boolean after = (single || multi) && tests.stream().anyMatch(x -> x.block() != BenchTest.Block.CPU);
            return ((single && multi) ? cooldownSec : 0) + (after ? cooldownSec : 0);
        }

        /** Rough duration in seconds, for the screen. */
        public double estimateSec() {
            double s = 0;
            int cpuTasks = CpuTask.values().length;
            if (tests.contains(BenchTest.CPU_SINGLE) || tests.contains(BenchTest.CPU_MULTI)) s += warmupMs / 1000.0;
            if (tests.contains(BenchTest.CPU_SINGLE)) s += repeats * cpuTasks * cpuMsPerTask / 1000.0;
            if (tests.contains(BenchTest.CPU_MULTI)) s += repeats * cpuTasks * cpuMsPerTask / 1000.0;
            s += 1 + pauses(); // a look at the CPU load before the start, and pauses to cool down
            if (tests.contains(BenchTest.RAM_BANDWIDTH)) s += 0.5 + repeats * ramMs / 1000.0;
            if (tests.contains(BenchTest.RAM_LATENCY)) s += 1 + repeats * ramMs / 1000.0;
            if (disk()) {
                double gb = fileBytes / (1024.0 * DiskBench.MB);
                s += repeats * (gb * 2 / 1.0); // about 1 GB/s each way on an average SSD
                if (tests.contains(BenchTest.DISK_RANDOM)) s += repeats * randomMs / 1000.0;
                if (tests.contains(BenchTest.DISK_RANDOM_Q32)) s += repeats * randomMs / 1000.0;
            }
            return s;
        }

        boolean disk() {
            return tests.stream().anyMatch(x -> x.block() == BenchTest.Block.DISK);
        }
    }

    private final Options o;
    private final ProgressListener l;
    private final CancellationToken t;
    private final String cpuName;
    private double done;
    private final double total;

    public BenchmarkRunner(Options options, String cpuName, ProgressListener listener, CancellationToken token) {
        this.o = options;
        this.cpuName = cpuName;
        this.l = listener;
        this.t = token;
        this.total = Math.max(1, options.estimateSec());
    }

    public BenchResult run() throws IOException, InterruptedException {
        Map<BenchTest, List<Double>> values = new EnumMap<>(BenchTest.class);
        Map<BenchTest, String> notes = new EnumMap<>(BenchTest.class);
        List<String> skipped = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<CpuTask> tasks = List.of(CpuTask.values());

        // ---- before the start: other programs busy, power saving
        step(tr("ПРОВЕРКА ФОНА"));
        double load = FreqWatch.backgroundLoad(1000);
        advance(1);
        if (load >= BUSY_PCT) {
            String w = tr("Перед тестом процессор уже был занят на {0}% — другие программы занижают результат. Закройте их и повторите.", Math.round(load));
            warnings.add(w);
            l.log(Level.WARN, w);
        }
        String power = power();
        if (power != null) {
            warnings.add(power);
            l.log(Level.WARN, power);
        }

        // ---- CPU
        boolean single = o.tests().contains(BenchTest.CPU_SINGLE);
        boolean multi = o.tests().contains(BenchTest.CPU_MULTI);
        if (single || multi) {
            try (FreqWatch watch = new FreqWatch()) {
                step(tr("CPU · ПРОГРЕВ"));
                CpuBench.warmUp(tasks, o.warmupMs(), t);
                advance(o.warmupMs() / 1000.0);
                if (single) cpu(BenchTest.CPU_SINGLE, 1, tasks, values);
                if (single && multi) cooldown();
                if (multi) cpu(BenchTest.CPU_MULTI, o.threads(), tasks, values);
                String fell = FreqWatch.verdict(watch.samples());
                if (fell != null) {
                    warnings.add(fell);
                    l.log(Level.WARN, fell);
                }
            }
            if (o.tests().stream().anyMatch(x -> x.block() != BenchTest.Block.CPU)) cooldown();
        }

        // ---- RAM
        if (o.tests().contains(BenchTest.RAM_BANDWIDTH)) {
            step(tr("RAM · СКОРОСТЬ"));
            for (int r = 0; r < o.repeats(); r++) {
                values.computeIfAbsent(BenchTest.RAM_BANDWIDTH, k -> new ArrayList<>()).add(RamBench.bandwidth(o.ramMs(), t));
                advance(o.ramMs() / 1000.0 + (r == 0 ? 0.5 : 0));
            }
            logResult(BenchTest.RAM_BANDWIDTH, values);
        }
        if (o.tests().contains(BenchTest.RAM_LATENCY)) {
            step(tr("RAM · ЗАДЕРЖКА"));
            for (int r = 0; r < o.repeats(); r++) {
                values.computeIfAbsent(BenchTest.RAM_LATENCY, k -> new ArrayList<>()).add(RamBench.latency(o.ramMs(), t));
                advance(o.ramMs() / 1000.0 + (r == 0 ? 1 : 0));
            }
            logResult(BenchTest.RAM_LATENCY, values);
        }
        System.gc(); // give the big arrays back before the disk test

        // ---- DISK
        if (o.disk()) disk(values, notes, skipped);

        // ---- scores
        List<BenchResult.TestResult> results = new ArrayList<>();
        Map<BenchTest, Double> scores = new EnumMap<>(BenchTest.class);
        for (BenchTest test : BenchTest.values()) {
            List<Double> v = values.get(test);
            if (v == null || v.isEmpty()) continue;
            double median = ScoreCalculator.median(v);
            double score = ScoreCalculator.score(test, median);
            scores.put(test, score);
            results.add(new BenchResult.TestResult(test, round(median), Math.round(score), notes.getOrDefault(test, "")));
        }
        Map<String, Double> blocks = new LinkedHashMap<>();
        ScoreCalculator.blocks(scores).forEach((b, s) -> blocks.put(b.name(), (double) Math.round(s)));
        double totalScore = Math.round(ScoreCalculator.total(blocks.values()));
        l.progress(1, tr("ГОТОВО"));
        return new BenchResult(Instant.now().toString(), o.mode(), cpuName, o.threads(), o.diskRoot(),
                o.fileBytes() / DiskBench.MB, o.repeats(), results, blocks, totalScore, skipped, List.copyOf(warnings));
    }

    /** CPU load before the test above which other programs are said to be busy. */
    static final double BUSY_PCT = 20;

    /** Power settings warning; a separate method so tests can run without asking Windows. */
    String power() {
        try {
            return PowerInfo.read().warning();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Lets the processor cool down between the tests, so that the next one starts in the same conditions. */
    private void cooldown() throws InterruptedException {
        if (o.cooldownSec() <= 0) return;
        for (int s = o.cooldownSec(); s > 0; s--) {
            step(tr("ОСТЫВАНИЕ · {0} с", s));
            for (int i = 0; i < 10; i++) {
                t.throwIfCancelled();
                Thread.sleep(100);
            }
            advance(1);
        }
    }

    /** Runs every task several times with the given number of threads and adds a score for each repeat. */
    private void cpu(BenchTest test, int threads, List<CpuTask> tasks, Map<BenchTest, List<Double>> values)
            throws InterruptedException {
        step(test == BenchTest.CPU_SINGLE ? "CPU · SINGLE" : tr("CPU · MULTI · {0} потоков", threads));
        Map<CpuTask, List<Double>> rates = new EnumMap<>(CpuTask.class);
        for (int r = 0; r < o.repeats(); r++) {
            for (CpuTask task : tasks) {
                t.throwIfCancelled();
                rates.computeIfAbsent(task, k -> new ArrayList<>()).add(CpuBench.rate(task, threads, o.cpuMsPerTask(), t));
                advance(o.cpuMsPerTask() / 1000.0);
            }
            Map<CpuTask, Double> run = new EnumMap<>(CpuTask.class);
            rates.forEach((k, v) -> run.put(k, v.get(v.size() - 1)));
            values.computeIfAbsent(test, k -> new ArrayList<>()).add(ScoreCalculator.cpuPoints(run, test == BenchTest.CPU_MULTI));
        }
        String prefix = test == BenchTest.CPU_SINGLE ? tr("1 поток · ") : tr("{0} потоков · ", threads);
        rates.forEach((task, v) -> l.log(Level.OK, dots(prefix + task.title()) + " " + fmt(ScoreCalculator.median(v)) + " " + task.unit()));
        logResult(test, values);
    }

    /** Measures the disk with a temporary file. Without enough free space the block is skipped, not failed. */
    private void disk(Map<BenchTest, List<Double>> values, Map<BenchTest, String> notes, List<String> skipped)
            throws IOException, InterruptedException {
        Path dir = DiskBench.folderFor(o.diskRoot());
        if (!DiskBench.enoughSpace(dir, o.fileBytes())) {
            String why = tr("мало места на {0}: нужно {1} MB + 1 GB запаса", o.diskRoot(), o.fileBytes() / DiskBench.MB);
            l.log(Level.SKIP, tr("Диск пропущен — {0}", why));
            skipped.add(tr("ДИСК: {0}", why));
            return;
        }
        double gb = o.fileBytes() / (1024.0 * DiskBench.MB);
        try (DiskBench d = new DiskBench(dir, o.fileBytes())) {
            String note = d.direct() ? "" : tr("возможно влияние кэша");
            if (!d.direct()) l.log(Level.WARN, tr("Диск не разрешает чтение мимо кэша Windows — результат может быть завышен"));
            for (int r = 0; r < o.repeats(); r++) {
                step(tr("ДИСК · ЗАПИСЬ {0}/{1}", r + 1, o.repeats()));
                double w = d.write(t, f -> {});
                advance(gb);
                values.computeIfAbsent(BenchTest.DISK_WRITE, k -> new ArrayList<>()).add(w);
                step(tr("ДИСК · ЧТЕНИЕ {0}/{1}", r + 1, o.repeats()));
                double rd = d.read(t, f -> {});
                advance(gb);
                values.computeIfAbsent(BenchTest.DISK_READ, k -> new ArrayList<>()).add(rd);
                if (o.tests().contains(BenchTest.DISK_RANDOM)) {
                    step(tr("ДИСК · СЛУЧАЙНЫЕ 4K {0}/{1}", r + 1, o.repeats()));
                    values.computeIfAbsent(BenchTest.DISK_RANDOM, k -> new ArrayList<>()).add(d.random(o.randomMs(), t));
                    advance(o.randomMs() / 1000.0);
                }
                if (o.tests().contains(BenchTest.DISK_RANDOM_Q32)) {
                    step(tr("ДИСК · 4K ОЧЕРЕДЬ 32 {0}/{1}", r + 1, o.repeats()));
                    values.computeIfAbsent(BenchTest.DISK_RANDOM_Q32, k -> new ArrayList<>()).add(d.randomParallel(o.randomMs(), 32, t));
                    advance(o.randomMs() / 1000.0);
                }
            }
            if (!o.tests().contains(BenchTest.DISK_WRITE)) values.remove(BenchTest.DISK_WRITE);
            if (!o.tests().contains(BenchTest.DISK_READ)) values.remove(BenchTest.DISK_READ);
            for (BenchTest test : List.of(BenchTest.DISK_WRITE, BenchTest.DISK_READ, BenchTest.DISK_RANDOM, BenchTest.DISK_RANDOM_Q32)) {
                if (values.containsKey(test)) {
                    if (!note.isEmpty()) notes.put(test, note);
                    logResult(test, values);
                }
            }
        }
        l.log(Level.INFO, tr("Временный файл удалён"));
    }

    private void logResult(BenchTest test, Map<BenchTest, List<Double>> values) {
        double v = ScoreCalculator.median(values.get(test));
        l.log(Level.OK, tr("{0} {1} {2}  →  {3} баллов", dots(test.title()), fmt(v), test.unit(), Math.round(ScoreCalculator.score(test, v))));
    }

    private String current = "";

    private void step(String name) {
        current = name;
        l.progress(Math.min(0.99, done / total), name);
    }

    private void advance(double sec) {
        done += sec;
        l.progress(Math.min(0.99, done / total), current);
    }

    static String dots(String s) {
        StringBuilder b = new StringBuilder(s).append(' ');
        while (b.length() < 34) b.append('.');
        return b.toString();
    }

    public static String fmt(double v) {
        if (v >= 100) return String.format(Locale.ROOT, "%,.0f", v).replace(',', ' ');
        if (v >= 10) return String.format(Locale.ROOT, "%.1f", v);
        return String.format(Locale.ROOT, "%.2f", v);
    }

    static double round(double v) {
        return v >= 100 ? Math.round(v) : Math.round(v * 100) / 100.0;
    }

    public static Set<BenchTest> all() {
        return EnumSet.allOf(BenchTest.class);
    }
}
