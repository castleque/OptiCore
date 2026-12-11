package com.winx.tools.benchmark.logic;

import java.util.List;
import java.util.Map;

/**
 * One benchmark run, as stored in {@code history.json} under "benchmark" (SRS FR-B10).
 *
 * @param mode    preset name shown in the comparison, e.g. "ПОЛНЫЙ"
 * @param blocks  block name (CPU, RAM, DISK) → points
 * @param skipped tests that could not run, with the reason
 * @param warnings why the result may be lower than the PC can do (clock fell, power saving, busy CPU)
 * @param machine  the computer the test ran on, e.g. "Ноутбук · Firebat Huan 16B Air · AMD Ryzen 7 H 255 · 8 ядер / 16 потоков · RAM 31.3 GB";
 *                 null for runs saved before 5.5
 */
public record BenchResult(String time, String mode, String cpu, int threads, String disk, long fileMb, int repeats,
                          List<TestResult> tests, Map<String, Double> blocks, double total, List<String> skipped,
                          List<String> warnings, String machine) {

    public BenchResult(String time, String mode, String cpu, int threads, String disk, long fileMb, int repeats,
                       List<TestResult> tests, Map<String, Double> blocks, double total, List<String> skipped) {
        this(time, mode, cpu, threads, disk, fileMb, repeats, tests, blocks, total, skipped, List.of(), null);
    }

    public BenchResult(String time, String mode, String cpu, int threads, String disk, long fileMb, int repeats,
                       List<TestResult> tests, Map<String, Double> blocks, double total, List<String> skipped,
                       List<String> warnings) {
        this(time, mode, cpu, threads, disk, fileMb, repeats, tests, blocks, total, skipped, warnings, null);
    }

    public BenchResult withMachine(String m) {
        return new BenchResult(time, mode, cpu, threads, disk, fileMb, repeats, tests, blocks, total, skipped, warnings, m);
    }

    /** Runs saved before 5.3 have none. */
    @Override
    public List<String> warnings() {
        return warnings == null ? List.of() : warnings;
    }

    /**
     * @param note e.g. "возможно влияние кэша"; empty if none
     */
    public record TestResult(BenchTest test, double value, double score, String note) {}

    public TestResult get(BenchTest t) {
        return tests.stream().filter(r -> r.test() == t).findFirst().orElse(null);
    }

    public Double block(BenchTest.Block b) {
        return blocks.get(b.name());
    }

    /** Same tests as the other run: then the totals can be compared. */
    public boolean comparable(BenchResult o) {
        return o != null && tests.stream().map(TestResult::test).toList()
                .equals(o.tests.stream().map(TestResult::test).toList());
    }
}
