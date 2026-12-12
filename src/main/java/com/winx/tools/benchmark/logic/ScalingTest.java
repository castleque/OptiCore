package com.winx.tools.benchmark.logic;

import com.winx.core.CancellationToken;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BiConsumer;

import static com.winx.core.L.tr;

/**
 * The same CPU jobs on 1, 2, 4 … all threads: how much each extra thread adds. Past the number of
 * physical cores the extra threads are Hyper-Threading / SMT and add much less; a curve that flattens
 * earlier points to cooling or power limits.
 */
public final class ScalingTest {

    /** @param speedup points / points on one thread; @param efficiency speedup / threads, % */
    public record Step(int threads, double points, double speedup, double efficiency) {}

    public record Result(List<Step> steps, int cores, int logical, String verdict) {}

    private ScalingTest() {}

    /** 1, 2, 4, 8 … up to {@code logical}, plus the core count and the thread count themselves. */
    public static List<Integer> counts(int cores, int logical) {
        TreeSet<Integer> s = new TreeSet<>();
        for (int n = 1; n < logical; n *= 2) s.add(n);
        if (cores > 0 && cores <= logical) s.add(cores);
        s.add(Math.max(1, logical));
        return List.copyOf(s);
    }

    /** About 0.4 s per job and thread count, after a short warm-up. */
    public static Result run(int cores, int logical, long msPerTask, CancellationToken t, BiConsumer<Step, Double> onStep)
            throws InterruptedException {
        List<CpuTask> tasks = List.of(CpuTask.values());
        CpuBench.warmUp(tasks, 1000, t);
        List<Integer> counts = counts(cores, logical);
        List<Step> steps = new ArrayList<>();
        Double base = null;
        for (int i = 0; i < counts.size(); i++) {
            int n = counts.get(i);
            Map<CpuTask, Double> rates = new EnumMap<>(CpuTask.class);
            for (CpuTask task : tasks) rates.put(task, CpuBench.rate(task, n, msPerTask, t));
            double pts = ScoreCalculator.cpuPoints(rates, false); // one-thread scale: points grow with threads
            if (base == null) base = pts;
            Step s = step(n, pts, base);
            steps.add(s);
            onStep.accept(s, (i + 1) / (double) counts.size());
        }
        return new Result(List.copyOf(steps), cores, logical, verdict(steps, cores));
    }

    static Step step(int n, double pts, double base) {
        double sp = base <= 0 ? 0 : pts / base;
        return new Step(n, Math.round(pts), Math.round(sp * 100) / 100.0, Math.round(sp / n * 1000) / 10.0);
    }

    /** What the curve says, in plain words. */
    public static String verdict(List<Step> steps, int cores) {
        if (steps.size() < 2) return tr("Один поток — сравнивать не с чем.");
        Step last = steps.get(steps.size() - 1);
        Step atCores = steps.stream().filter(s -> s.threads() == cores).findFirst().orElse(null);
        StringBuilder b = new StringBuilder(tr("Все {0} потоков вместе быстрее одного в {1} раза.", last.threads(), String.format(java.util.Locale.ROOT, "%.1f", last.speedup()).replace('.', com.winx.core.L.decimalPoint())));
        if (atCores != null && atCores != last) {
            double smt = (last.points() - atCores.points()) / atCores.points() * 100;
            b.append(tr(" До ")).append(cores).append(tr(" потоков (по числу ядер) эффективность ")).append(Math.round(atCores.efficiency()))
                    .append(tr("%; дополнительные потоки Hyper-Threading/SMT дают ещё ")).append(Math.round(smt)).append(tr("% — это нормально."));
            if (atCores.efficiency() < 60) {
                b.append(tr(" Ядра работают вместе заметно хуже ожидаемого: похоже, процессор упирается в охлаждение или лимит мощности."));
            }
        } else if (last.efficiency() < 50) {
            b.append(tr(" Прирост от потоков небольшой: похоже, процессор упирается в охлаждение или лимит мощности."));
        }
        return b.toString();
    }
}
