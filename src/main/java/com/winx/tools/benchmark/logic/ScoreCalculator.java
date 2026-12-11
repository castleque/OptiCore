package com.winx.tools.benchmark.logic;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Points (SRS FR-B08): result / reference × 1000; blocks and total are geometric means. */
public final class ScoreCalculator {

    private ScoreCalculator() {}

    public static double score(BenchTest t, double value) {
        if (value <= 0) return 0;
        double ref = BenchmarkReference.of(t);
        return (t.higherIsBetter() ? value / ref : ref / value) * 1000;
    }

    /** CPU points: geometric mean of task rates against their references. */
    static double cpuPoints(Map<CpuTask, Double> rates, boolean multi) {
        double[] ratios = rates.entrySet().stream().mapToDouble(e -> e.getValue()
                / (BenchmarkReference.CPU_TASK_SINGLE.get(e.getKey()) * (multi ? BenchmarkReference.MULTI_FACTOR : 1)))
                .toArray();
        return geomean(ratios) * 1000;
    }

    public static Map<BenchTest.Block, Double> blocks(Map<BenchTest, Double> scores) {
        Map<BenchTest.Block, Double> out = new EnumMap<>(BenchTest.Block.class);
        for (BenchTest.Block b : BenchTest.Block.values()) {
            double[] s = scores.entrySet().stream().filter(e -> e.getKey().block() == b)
                    .mapToDouble(Map.Entry::getValue).toArray();
            if (s.length > 0) out.put(b, geomean(s));
        }
        return out;
    }

    /** Total of the blocks that ran; 0 when none. */
    public static double total(Collection<Double> blockScores) {
        return blockScores.isEmpty() ? 0 : geomean(blockScores.stream().mapToDouble(Double::doubleValue).toArray());
    }

    public static double geomean(double... v) {
        if (v.length == 0) return 0;
        double logSum = 0;
        for (double x : v) {
            if (x <= 0) return 0;
            logSum += Math.log(x);
        }
        return Math.exp(logSum / v.length);
    }

    public static double median(List<Double> values) {
        if (values.isEmpty()) return 0;
        List<Double> s = new java.util.ArrayList<>(values);
        s.sort(null);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }
}
