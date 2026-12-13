package com.winx.tools.benchmark.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

/** The formulas of the score and short runs of the real tests. */
class BenchmarkTest {

    // ------------------------------------------------------------ scores

    @Test
    void scoreIsResultOverReference() {
        assertEquals(1000, ScoreCalculator.score(BenchTest.DISK_READ, BenchmarkReference.DISK_READ_MBPS), 1e-9);
        assertEquals(2000, ScoreCalculator.score(BenchTest.DISK_READ, 2 * BenchmarkReference.DISK_READ_MBPS), 1e-9);
        // latency: lower is better
        assertEquals(2000, ScoreCalculator.score(BenchTest.RAM_LATENCY, BenchmarkReference.RAM_LATENCY_NS / 2), 1e-9);
        assertEquals(0, ScoreCalculator.score(BenchTest.RAM_LATENCY, 0));
        assertEquals(1234, ScoreCalculator.score(BenchTest.CPU_SINGLE, 1234), 1e-9, "CPU tests are already points");
    }

    @Test
    void blocksAndTotalAreGeometricMeans() {
        assertEquals(4, ScoreCalculator.geomean(2, 8), 1e-9);
        assertEquals(0, ScoreCalculator.geomean());
        assertEquals(0, ScoreCalculator.geomean(5, 0));
        Map<BenchTest, Double> s = new EnumMap<>(BenchTest.class);
        s.put(BenchTest.CPU_SINGLE, 1000.0);
        s.put(BenchTest.CPU_MULTI, 4000.0);
        s.put(BenchTest.DISK_READ, 9000.0);
        Map<BenchTest.Block, Double> b = ScoreCalculator.blocks(s);
        assertEquals(2000, b.get(BenchTest.Block.CPU), 1e-6);
        assertEquals(9000, b.get(BenchTest.Block.DISK), 1e-6);
        assertNull(b.get(BenchTest.Block.RAM), "a block that did not run has no score");
        assertEquals(Math.sqrt(2000 * 9000.0), ScoreCalculator.total(b.values()), 1e-6);
        assertEquals(0, ScoreCalculator.total(List.of()));
    }

    @Test
    void medianOfRepeats() {
        assertEquals(5, ScoreCalculator.median(List.of(9.0, 1.0, 5.0)));
        assertEquals(4, ScoreCalculator.median(List.of(1.0, 3.0, 5.0, 9.0)));
        assertEquals(0, ScoreCalculator.median(List.of()));
    }

    @Test
    void referencePcScoresAThousand() {
        Map<CpuTask, Double> single = new EnumMap<>(BenchmarkReference.CPU_TASK_SINGLE);
        assertEquals(1000, ScoreCalculator.cpuPoints(single, false), 1e-6);
        Map<CpuTask, Double> multi = new EnumMap<>(CpuTask.class);
        single.forEach((k, v) -> multi.put(k, v * BenchmarkReference.MULTI_FACTOR));
        assertEquals(1000, ScoreCalculator.cpuPoints(multi, true), 1e-6);
        Map<CpuTask, Double> twice = new EnumMap<>(CpuTask.class);
        single.forEach((k, v) -> twice.put(k, v * 2));
        assertEquals(2000, ScoreCalculator.cpuPoints(twice, false), 1e-6);
    }

    // ------------------------------------------------------------ CPU and memory

    @Test
    void cpuJobsGiveTheSameAnswerEveryTime() {
        for (CpuTask t : CpuTask.values()) {
            long a = t.worker().op();
            CpuTask.Worker w = t.worker();
            assertEquals(a, w.op(), t.title());
            assertEquals(a, w.op(), t.title() + ", second run on the same buffers");
        }
        assertEquals(348_513, CpuTask.PRIMES.worker().op(), "primes below 5 000 000");
    }

    @Test
    void cpuRateMeasuresWorkOnSeveralThreads() throws Exception {
        CancellationToken t = new CancellationToken();
        double one = CpuBench.rate(CpuTask.SHA256, 1, 300, t);
        double two = CpuBench.rate(CpuTask.SHA256, 2, 300, t);
        assertTrue(one > 0);
        assertTrue(two > one * 1.2, "two threads do more: " + one + " vs " + two);
    }

    @Test
    void cpuRateStopsQuicklyWhenCancelled() {
        CancellationToken t = new CancellationToken();
        new Thread(() -> {
            try { Thread.sleep(200); } catch (InterruptedException ignored) {}
            t.cancel();
        }).start();
        long start = System.nanoTime();
        assertThrows(CancellationException.class, () -> CpuBench.rate(CpuTask.MATRIX, 2, 30_000, t));
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000);
    }

    @Test
    void memoryOnSmallArrays() {
        CancellationToken t = new CancellationToken();
        assertTrue(RamBench.bandwidth(1 << 20, 100, t) > 0.1);
        double ns = RamBench.latency(1 << 16, 100, t);
        assertTrue(ns > 0 && ns < 1000, "latency " + ns);
    }

    @Test
    void chaseCycleVisitsEveryIndexOnce() {
        int[] next = RamBench.cycle(1000, new java.util.Random(1));
        boolean[] seen = new boolean[1000];
        int p = 0;
        for (int i = 0; i < 1000; i++) {
            assertFalse(seen[p], "visited twice before the end of the cycle");
            seen[p] = true;
            p = next[p];
        }
        assertEquals(0, p, "one cycle through all 1000");
    }

    // ------------------------------------------------------------ disk

    @Test
    void diskTestOnSmallFileAndAlwaysDeletes(@TempDir Path dir) throws Exception {
        CancellationToken t = new CancellationToken();
        Path file;
        try (DiskBench d = new DiskBench(dir, 16 * DiskBench.MB)) {
            file = d.file();
            List<Double> progress = new ArrayList<>();
            assertTrue(d.write(t, progress::add) > 0);
            assertEquals(1.0, progress.get(progress.size() - 1), 1e-9);
            assertEquals(16 * DiskBench.MB, Files.size(file));
            assertTrue(d.read(t, f -> {}) > 0);
            assertTrue(d.random(200, t) > 0);
            assertTrue(d.randomParallel(200, 8, t) > 0);
        }
        assertFalse(Files.exists(file), "deleted after the test");
    }

    @Test
    void cancelledDiskTestStillDeletesTheFile(@TempDir Path dir) throws Exception {
        CancellationToken t = new CancellationToken();
        Path file;
        try (DiskBench d = new DiskBench(dir, 16 * DiskBench.MB)) {
            file = d.file();
            assertThrows(CancellationException.class, () -> d.write(t, f -> {
                if (f > 0.3) t.cancel();
            }));
        }
        assertFalse(Files.exists(file));
    }

    @Test
    void spaceCheckNeedsFilePlusReserve(@TempDir Path dir) {
        assertTrue(DiskBench.enoughSpace(dir, DiskBench.MB));
        assertFalse(DiskBench.enoughSpace(dir, Long.MAX_VALUE / 2));
    }

    // ------------------------------------------------------------ runner

    @Test
    void runnerDoesOnlyTheChosenTestsAndScoresThem() throws Exception {
        BenchmarkRunner.Options o = new BenchmarkRunner.Options("CPU", EnumSet.of(BenchTest.CPU_SINGLE), 2, "C:\\",
                DiskBench.MB, 3, 100, 60, 100, 100);
        List<String> log = new ArrayList<>();
        List<Double> fractions = new ArrayList<>();
        BenchResult r = new BenchmarkRunner(o, "test cpu", new ProgressListener() {
            @Override public void progress(double f, String step) { fractions.add(f); }
            @Override public void log(Level level, String message) { log.add(message); }
        }, new CancellationToken()).run();
        assertEquals(1, r.tests().size());
        assertEquals(BenchTest.CPU_SINGLE, r.tests().get(0).test());
        assertTrue(r.total() > 0);
        assertEquals(r.block(BenchTest.Block.CPU), r.total(), 1);
        assertNull(r.block(BenchTest.Block.DISK));
        assertTrue(log.stream().anyMatch(l -> l.contains("SHA-256")));
        assertEquals(1.0, fractions.get(fractions.size() - 1));
        assertEquals(3, r.repeats());
    }

    @Test
    void comparableOnlyWithTheSameTests() {
        BenchResult a = result(List.of(BenchTest.CPU_SINGLE, BenchTest.RAM_LATENCY));
        assertTrue(a.comparable(result(List.of(BenchTest.CPU_SINGLE, BenchTest.RAM_LATENCY))));
        assertFalse(a.comparable(result(List.of(BenchTest.CPU_SINGLE))));
        assertFalse(a.comparable(null));
    }

    private static BenchResult result(List<BenchTest> tests) {
        return new BenchResult("2026-12-11T10:00:00Z", "M", "cpu", 4, "C:\\", 1024, 3,
                tests.stream().map(t -> new BenchResult.TestResult(t, 1, 1000, "")).toList(), Map.of("CPU", 1000.0), 1000, List.of());
    }

    // ------------------------------------------------------------ stress

    @Test
    void stressSummaryFindsThrottling() {
        List<StressTest.Sample> s = new ArrayList<>();
        Telemetry.Reading tr = new Telemetry.Reading(100, 3000, null);
        for (int sec = 1; sec <= 60; sec++) {
            double cpu = sec <= 30 ? 1000 : 800; // slower in the second half
            s.add(new StressTest.Sample(sec, cpu, null, null, tr, 0));
        }
        StressTest.Config cfg = new StressTest.Config(true, 4, null, false, 0, false, "C:\\", 0, false, 60);
        StressTest.Result r = StressTest.summarize(cfg, s, 60, 0, 0, false, null);
        assertEquals(1000, r.cpuStart(), 1e-9);
        assertEquals(800, r.cpuEnd(), 1e-9);
        assertEquals(-20, r.cpuDropPct(), 1e-9);
        assertNull(r.ramAvgGBps());
        assertNull(r.maxTempC());
        assertEquals("CPU · 4 потока · все задачи", r.what());
    }

    @Test
    void shortStressHasNoStartEndComparison() {
        List<StressTest.Sample> s = new ArrayList<>();
        for (int sec = 1; sec <= 10; sec++) {
            s.add(new StressTest.Sample(sec, 900.0, 5.0, null, new Telemetry.Reading(50, 2000, 70.0), 0));
        }
        StressTest.Config cfg = new StressTest.Config(true, 1, CpuTask.MATRIX, true, 512, false, "C:\\", 0, false, 0);
        StressTest.Result r = StressTest.summarize(cfg, s, 10, 0, 0, true, null);
        assertNull(r.cpuDropPct());
        assertEquals(900, r.cpuAvg(), 1e-9);
        assertEquals(5, r.ramAvgGBps(), 1e-9);
        assertEquals(70, r.maxTempC(), 1e-9);
        assertTrue(r.stoppedByUser());
        assertEquals("CPU · 1 поток · Матрицы 256×256 + RAM 512 MB", r.what());
    }

    @Test
    void realStressFindsNoErrorsAndStops() throws Exception {
        CancellationToken t = new CancellationToken();
        List<StressTest.Sample> samples = new ArrayList<>();
        StressTest.Config cfg = new StressTest.Config(true, 2, CpuTask.SHA256, true, 64, false, "C:\\", 0, false, 3);
        StressTest.Result r = StressTest.run(cfg, t, new StressTest.Listener() {
            @Override public void sample(StressTest.Sample s) { samples.add(s); }
            @Override public void log(String line) {}
        });
        assertTrue(samples.size() >= 2);
        assertEquals(0, r.cpuErrors());
        assertEquals(0, r.ramErrors());
        assertNotNull(r.cpuAvg());
        assertNotNull(r.ramAvgGBps());
        assertFalse(r.stoppedByUser());
    }

    // ------------------------------------------------------------ history and settings

    @Test
    void historyKeepsRunsAndStressApart(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("history.json");
        Files.writeString(file, "{\"network\":[]}");
        BenchHistory h = new BenchHistory(file);
        h.add(result(List.of(BenchTest.CPU_SINGLE)));
        h.add(StressTest.summarize(new StressTest.Config(false, 0, null, true, 256, false, "C:\\", 0, false, 0),
                List.of(), 1, 0, 0, true, null));
        assertEquals(1, h.runs().size());
        assertEquals(BenchTest.CPU_SINGLE, h.runs().get(0).tests().get(0).test());
        assertEquals(1, h.stress().size());
        assertTrue(Files.readString(file).contains("\"network\""), "other tools untouched");
    }

    @Test
    void benchmarkSettingsAreKeptInRange() {
        Settings s = new Settings();
        s.benchmark.fileMb = 333;
        s.benchmark.repeats = 7;
        s.benchmark.stressRamMb = 1;
        s.benchmark.stressMinutes = -5;
        s.normalized();
        assertEquals(1024, s.benchmark.fileMb);
        assertEquals(3, s.benchmark.repeats);
        assertEquals(256, s.benchmark.stressRamMb);
        assertEquals(0, s.benchmark.stressMinutes);
    }
}
