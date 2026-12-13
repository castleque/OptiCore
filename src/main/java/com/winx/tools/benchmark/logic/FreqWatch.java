package com.winx.tools.benchmark.logic;

import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * Watches the CPU clock while the CPU tests run. A clock that falls well below where it started
 * means the processor got hot or hit its power limit: the CPU points are then lower than the PC can do.
 */
public final class FreqWatch implements AutoCloseable {

    /** A fall of more than this is reported. */
    public static final double DROP_PCT = 15;

    private final List<Double> mhz = new ArrayList<>();
    private final Thread thread;
    private volatile boolean stop;

    /** Writes down the processor frequency twice a second while the tests run. */
    public FreqWatch() {
        thread = new Thread(() -> {
            Telemetry tele;
            try {
                tele = new Telemetry();
            } catch (RuntimeException | LinkageError e) {
                return;
            }
            while (!stop) {
                double f = tele.read().freqMhz();
                if (f > 0) synchronized (mhz) { mhz.add(f); }
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "freq-watch");
        thread.setDaemon(true);
        thread.start();
    }

    public List<Double> samples() {
        synchronized (mhz) {
            return List.copyOf(mhz);
        }
    }

    @Override
    public void close() {
        stop = true;
        thread.interrupt();
    }

    /** Warning text, or null when the clock held. */
    public static String verdict(List<Double> mhz) {
        if (mhz.size() < 6) return null;
        double start = mhz.subList(0, Math.min(4, mhz.size())).stream().mapToDouble(Double::doubleValue).max().orElse(0);
        List<Double> tail = new ArrayList<>(mhz.subList(mhz.size() - 4, mhz.size()));
        tail.sort(null);
        double end = (tail.get(1) + tail.get(2)) / 2;
        if (start <= 0 || end >= start * (1 - DROP_PCT / 100)) return null;
        return tr("Частота процессора упала с {0} до {1} MHz ({2}%): он перегрелся или упёрся в лимит мощности, баллы CPU занижены. Дайте компьютеру остыть, поставьте паузу «Остывание» или проверьте охлаждение на вкладке «Нагрузка».", Math.round(start), Math.round(end), Math.round(100 * (end - start) / start));
    }

    /** Average load of the CPU over {@code ms} before the test: other programs at work. */
    public static double backgroundLoad(long ms) throws InterruptedException {
        try {
            Telemetry tele = new Telemetry();
            Thread.sleep(ms);
            return tele.read().loadPct();
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }
}
