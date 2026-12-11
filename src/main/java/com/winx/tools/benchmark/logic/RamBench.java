package com.winx.tools.benchmark.logic;

import com.winx.core.CancellationToken;

import java.util.Random;

/** Memory bandwidth and latency (SRS 7.2). */
public final class RamBench {

    /** Copied block: 128 MB source + 128 MB target = 256 MB, far beyond any CPU cache. */
    static final int COPY_LONGS = 16 * 1024 * 1024;
    /** Chased array: 64 MB of int indices. */
    static final int CHASE_INTS = 16 * 1024 * 1024;

    private RamBench() {}

    /** GB/s copied (bytes read once and written once per copy). */
    public static double bandwidth(long ms, CancellationToken t) {
        return bandwidth(COPY_LONGS, ms, t);
    }

    static double bandwidth(int longs, long ms, CancellationToken t) {
        long[] src = new long[longs];
        long[] dst = new long[longs];
        for (int i = 0; i < longs; i++) src[i] = i;
        System.arraycopy(src, 0, dst, 0, longs); // touch every page first
        long copies = 0;
        long start = System.nanoTime();
        long end = start + ms * 1_000_000;
        do {
            t.throwIfCancelled();
            System.arraycopy(src, 0, dst, 0, longs);
            copies++;
        } while (System.nanoTime() < end);
        long took = System.nanoTime() - start;
        if (dst[longs - 1] != longs - 1) throw new IllegalStateException("memory copy check failed");
        return copies * (double) longs * 8 / (took / 1e9) / 1e9;
    }

    /** Average nanoseconds of one dependent random memory access. */
    public static double latency(long ms, CancellationToken t) {
        return latency(CHASE_INTS, ms, t);
    }

    static double latency(int size, long ms, CancellationToken t) {
        int[] next = cycle(size, new Random(11));
        int p = 0;
        long steps = 0;
        long start = System.nanoTime();
        long end = start + ms * 1_000_000;
        do {
            t.throwIfCancelled();
            for (int i = 0; i < 1_000_000; i++) p = next[p];
            steps += 1_000_000;
        } while (System.nanoTime() < end);
        long took = System.nanoTime() - start;
        if (p < 0) throw new IllegalStateException("unreachable"); // keeps p alive
        return took / (double) steps;
    }

    /** One random cycle through all indices (Sattolo's shuffle): no shortcuts for the prefetcher. */
    static int[] cycle(int size, Random r) {
        int[] order = new int[size];
        for (int i = 0; i < size; i++) order[i] = i;
        for (int i = size - 1; i > 0; i--) {
            int j = r.nextInt(i);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        int[] next = new int[size];
        for (int i = 0; i < size; i++) next[order[i]] = order[(i + 1) % size];
        return next;
    }
}
