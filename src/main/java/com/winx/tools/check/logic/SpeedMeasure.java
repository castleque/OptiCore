package com.winx.tools.check.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.winx.core.AppLog;
import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.BenchTest;
import com.winx.tools.benchmark.logic.BenchmarkRunner;
import com.winx.tools.benchmark.logic.DiskBench;
import com.winx.tools.benchmark.logic.PowerInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Speed before and after a change: the same short processor and memory test twice, and a plain answer,
 * "no difference" included. Kept in measure.json, so a restart between the two is fine.
 *
 * One measurement is {@link #PASSES} separate passes. On a PC in use a single pass now and then falls by
 * 15-20% for no reason, so the best and the worst one are dropped, and a change is only named when the
 * rest of the two measurements do not overlap.
 */
public final class SpeedMeasure {

    /** Differences up to this are noise: passes on the same PC differ by about 3% each way on their own. */
    public static final double NOISE_PCT = 5;
    static final int PASSES = 5;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** @param power power plan and mode during the measurement, see {@link PowerInfo#label()}; may be null */
    public record Run(List<BenchResult> passes, boolean onBattery, String power) {

        /** When it ended. */
        public String time() {
            return passes.get(passes.size() - 1).time();
        }

        /** The middle pass. */
        public double total() {
            return middle(passes.stream().map(BenchResult::total).sorted().toList());
        }

        /** Points of a block in every pass but the best and the worst, ascending; empty when not measured. */
        List<Double> points(BenchTest.Block b) {
            List<Double> l = passes.stream().map(p -> p.block(b)).filter(Objects::nonNull).sorted().toList();
            return l.size() < 3 ? l : l.subList(1, l.size() - 1);
        }
    }

    public record Saved(Run before, Run after) {}

    public enum Change { FASTER, SLOWER, SAME, MIXED, NOT_COMPARABLE }

    /** @param notes reasons to doubt the numbers */
    public record Verdict(Change change, String text, List<String> notes) {}

    private final Path file;
    private Saved saved = new Saved(null, null);

    public SpeedMeasure(Path file) {
        this.file = file;
        try {
            if (file != null && Files.exists(file)) {
                Saved s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Saved.class);
                if (s != null && usable(s.before()) && usable(s.after())) saved = s;
            }
        } catch (IOException | RuntimeException e) {
            AppLog.warn("measure.json unreadable: " + e.getMessage());
        }
    }

    private static boolean usable(Run r) {
        return r == null || r.passes() != null && !r.passes().isEmpty();
    }

    /** One pass: processor and memory, about 7 seconds. The disk is left out: settings hardly change it. */
    static BenchmarkRunner.Options options(int threads, boolean first) {
        return new BenchmarkRunner.Options("ЗАМЕР", EnumSet.of(BenchTest.CPU_SINGLE, BenchTest.CPU_MULTI,
                BenchTest.RAM_BANDWIDTH, BenchTest.RAM_LATENCY), threads, "C:\\", 256 * DiskBench.MB, 1, first ? 2000 : 500, 400, 600, 1000);
    }

    /** About 35 seconds. */
    public static Run run(String cpu, int threads, ProgressListener l, CancellationToken t) throws IOException, InterruptedException {
        boolean battery = PowerInfo.onBattery();
        List<BenchResult> passes = new ArrayList<>();
        for (int i = 0; i < PASSES; i++) {
            int n = i;
            ProgressListener part = new ProgressListener() {
                @Override public void progress(double fraction, String step) {
                    l.progress((n + Math.max(0, fraction)) / PASSES, "проход " + (n + 1) + " из " + PASSES);
                }

                @Override public void log(Level level, String message) {}
            };
            passes.add(new BenchmarkRunner(options(threads, i == 0), cpu, part, t).run());
        }
        return new Run(List.copyOf(passes), battery || PowerInfo.onBattery(), PowerInfo.read().label());
    }

    public synchronized Saved saved() {
        return saved;
    }

    public synchronized void before(Run r) {
        save(new Saved(r, null));
    }

    public synchronized void after(Run r) {
        save(new Saved(saved.before(), r));
    }

    public synchronized void clear() {
        save(new Saved(null, null));
    }

    public static Verdict compare(Run before, Run after) {
        BenchResult b0 = before.passes().get(0);
        BenchResult a0 = after.passes().get(0);
        if (!a0.comparable(b0) || a0.threads() != b0.threads()) {
            return new Verdict(Change.NOT_COMPARABLE, "Эти замеры нельзя сравнить: условия теста разные. Начните заново.", List.of());
        }
        List<String> notes = new ArrayList<>();
        if (before.onBattery() != after.onBattery()) {
            notes.add("Один замер сделан от батареи, другой от розетки — разница может быть из-за этого.");
        }
        if (before.power() != null && after.power() != null && !before.power().equals(after.power())) {
            notes.add("Между замерами поменялось питание: " + before.power() + " → " + after.power() + ".");
        }
        if (busy(before) || busy(after)) {
            notes.add("Во время замера процессор был занят другими программами — закройте их и повторите.");
        }
        List<String> parts = new ArrayList<>();
        boolean up = false;
        boolean down = false;
        boolean unclear = false;
        for (BenchTest.Block block : BenchTest.Block.values()) {
            List<Double> b = before.points(block);
            List<Double> a = after.points(block);
            if (b.isEmpty() || a.isEmpty() || middle(b) <= 0) continue;
            double d = (middle(a) - middle(b)) / middle(b) * 100;
            boolean higher = a.get(0) > b.get(b.size() - 1);
            boolean lower = a.get(a.size() - 1) < b.get(0);
            if (d > NOISE_PCT && higher) up = true;
            else if (d < -NOISE_PCT && lower) down = true;
            else if (Math.abs(d) > NOISE_PCT) unclear = true;
            parts.add((block == BenchTest.Block.CPU ? "процессор " : block == BenchTest.Block.RAM ? "память " : "диск ") + percent(d));
        }
        String numbers = String.join(", ", parts) + ".";
        String again = " Чтобы исключить случайность, повторите замер «после».";
        if (up && down) return new Verdict(Change.MIXED, "Где-то быстрее, где-то медленнее: " + numbers + again, notes);
        if (up) return new Verdict(Change.FASTER, "Стало быстрее: " + numbers + again, notes);
        if (down) return new Verdict(Change.SLOWER, "Стало медленнее: " + numbers + again, notes);
        return new Verdict(Change.SAME, "Заметной разницы нет: " + numbers + (unclear
                ? " Результаты сильно плавают, поэтому этим цифрам верить нельзя. Закройте другие программы и повторите."
                : " До " + Math.round(NOISE_PCT) + "% — обычная погрешность."), notes);
    }

    private static double middle(List<Double> sorted) {
        return sorted.get(sorted.size() / 2);
    }

    /** Other programs were busy in most passes; one short burst is dropped with the worst pass. */
    private static boolean busy(Run r) {
        return r.passes().stream().filter(p -> p.warnings().stream().anyMatch(w -> w.startsWith(BenchmarkRunner.BUSY_WARNING)))
                .count() > r.passes().size() / 2;
    }

    static String percent(double d) {
        long n = Math.round(Math.abs(d));
        return n == 0 ? "0%" : (d > 0 ? "+" : "−") + n + "%";
    }

    private void save(Saved s) {
        saved = s;
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(s), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            AppLog.error("Cannot save measure.json", e);
        }
    }
}
