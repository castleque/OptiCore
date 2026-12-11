package com.winx.tools.benchmark.logic;

import com.winx.core.CancellationToken;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/** Runs CPU tasks on N threads for a fixed time and reports each task's rate. */
public final class CpuBench {

    private CpuBench() {}

    /** Each task in turn, {@code msPerTask} each, on {@code threads} threads. */
    public static Map<CpuTask, Double> run(List<CpuTask> tasks, int threads, long msPerTask, CancellationToken t)
            throws InterruptedException {
        Map<CpuTask, Double> out = new EnumMap<>(CpuTask.class);
        for (CpuTask task : tasks) {
            t.throwIfCancelled();
            out.put(task, rate(task, threads, msPerTask, t));
        }
        return out;
    }

    /** Warms the JIT: every task single-threaded for a while, result thrown away (SRS FR-B03). */
    public static void warmUp(List<CpuTask> tasks, long totalMs, CancellationToken t) throws InterruptedException {
        for (CpuTask task : tasks) rate(task, 1, Math.max(50, totalMs / tasks.size()), t);
    }

    static double rate(CpuTask task, int threads, long ms, CancellationToken t) throws InterruptedException {
        LongAdder ops = new LongAdder();
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> pool = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread th = new Thread(() -> {
                try {
                    CpuTask.Worker w = task.worker(); // buffers made before the clock starts
                    ready.countDown();
                    go.await();
                    while (!stop.get()) {
                        w.op();
                        ops.increment();
                    }
                } catch (InterruptedException ignored) {
                    // stopping
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                    ready.countDown();
                }
            }, "bench-cpu-" + i);
            th.setDaemon(true);
            th.setPriority(Thread.NORM_PRIORITY);
            pool.add(th);
            th.start();
        }
        ready.await();
        long start = System.nanoTime();
        go.countDown();
        long end = start + ms * 1_000_000;
        try {
            while (System.nanoTime() < end) {
                Thread.sleep(Math.min(50, Math.max(1, (end - System.nanoTime()) / 1_000_000)));
                if (t.isCancelled()) throw new CancellationException("Cancelled by user");
            }
        } finally {
            stop.set(true);
            // ops in flight finish within one operation (well under a second)
            for (Thread th : pool) th.join(2000);
        }
        long took = System.nanoTime() - start;
        if (failure.get() != null) throw new IllegalStateException("CPU test failed: " + failure.get(), failure.get());
        return task.rate(ops.sum(), took);
    }
}
