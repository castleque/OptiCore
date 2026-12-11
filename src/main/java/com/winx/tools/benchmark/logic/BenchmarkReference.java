package com.winx.tools.benchmark.logic;

import java.util.EnumMap;
import java.util.Map;

/**
 * Reference results of an average PC around 2020 (4 cores / 8 threads, dual-channel DDR4,
 * SATA SSD): such a PC scores about 1000 in every test (SRS FR-B08). Calibrated on a 2025 laptop
 * (Ryzen 7 H 255, 8 cores / 16 threads, DDR5, NVMe): its single-core rates divided by 1.35 and
 * its all-core points by 2.6 — the usual gap to a 4-core CPU of 2020 in public benchmarks.
 */
public final class BenchmarkReference {

    /** Per CPU task, single thread, in the task's own unit. */
    static final Map<CpuTask, Double> CPU_TASK_SINGLE = new EnumMap<>(Map.of(
            CpuTask.SHA256, 755.0,     // MB/s
            CpuTask.PRIMES, 64.0,      // sieves of 5 000 000 per second
            CpuTask.MATRIX, 3.4,       // GFLOPS
            CpuTask.DEFLATE, 15.4));   // MB/s

    /** All threads of the reference 4-core CPU together do this many times the single-thread work. */
    static final double MULTI_FACTOR = 5.2;

    static final double RAM_BANDWIDTH_GBPS = 8.0;
    static final double RAM_LATENCY_NS = 95.0;
    static final double DISK_WRITE_MBPS = 450.0;
    static final double DISK_READ_MBPS = 500.0;
    static final double DISK_RANDOM_IOPS = 8000.0;
    /**
     * 4K reads 32 at a time. A SATA SSD does about 90 000 IOPS in CrystalDiskMark (Q32), 32 Java
     * threads reach a little less: 75 000. The calibration laptop's NVMe does about 200 000.
     */
    static final double DISK_RANDOM_Q32_IOPS = 75000.0;

    private BenchmarkReference() {}

    /** Reference value of a test; CPU tests are already in points, so theirs is 1000. */
    public static double of(BenchTest t) {
        return switch (t) {
            case CPU_SINGLE, CPU_MULTI -> 1000;
            case RAM_BANDWIDTH -> RAM_BANDWIDTH_GBPS;
            case RAM_LATENCY -> RAM_LATENCY_NS;
            case DISK_WRITE -> DISK_WRITE_MBPS;
            case DISK_READ -> DISK_READ_MBPS;
            case DISK_RANDOM -> DISK_RANDOM_IOPS;
            case DISK_RANDOM_Q32 -> DISK_RANDOM_Q32_IOPS;
        };
    }
}
