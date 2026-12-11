package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/** 20 tiny requests → median ping, jitter and loss (SRS 6.2). */
public final class LatencyTest {

    public static final int COUNT = 20;

    /**
     * @param medianMs  null when nothing answered
     * @param jitterMs  mean absolute difference between neighbouring answers
     * @param lossPct   share of requests with no answer in 2 s
     */
    public record Result(Double medianMs, double jitterMs, double lossPct, List<Double> samples) {
        public boolean failed() {
            return medianMs == null;
        }
    }

    private LatencyTest() {}

    /** @param onSample called after each answer, with the ping in ms */
    public static Result run(SpeedTestBackend backend, int count, CancellationToken t, DoubleConsumer onSample)
            throws InterruptedException {
        // the first request opens the connection (TLS): it is not a fair ping
        try {
            backend.ping();
        } catch (java.io.IOException ignored) {
            // counted below
        }
        List<Double> answers = new ArrayList<>();
        int lost = 0;
        for (int i = 0; i < count; i++) {
            t.throwIfCancelled();
            try {
                double ms = backend.ping() / 1_000_000.0;
                answers.add(ms);
                onSample.accept(ms);
            } catch (java.io.IOException e) {
                lost++;
            }
        }
        return compute(answers, lost);
    }

    /** Statistics from answers in order; {@code lost} requests had none. */
    public static Result compute(List<Double> answers, int lost) {
        int total = answers.size() + lost;
        double loss = total == 0 ? 100 : 100.0 * lost / total;
        if (answers.isEmpty()) return new Result(null, 0, loss, List.of());
        return new Result(median(answers), jitter(answers), loss, List.copyOf(answers));
    }

    public static double median(List<Double> values) {
        List<Double> s = new ArrayList<>(values);
        s.sort(null);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    public static double jitter(List<Double> values) {
        if (values.size() < 2) return 0;
        double sum = 0;
        for (int i = 1; i < values.size(); i++) sum += Math.abs(values.get(i) - values.get(i - 1));
        return sum / (values.size() - 1);
    }
}
