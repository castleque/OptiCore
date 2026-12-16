package com.winx.tools.benchmark.logic;

import static com.winx.core.L.tr;

/** What a number of points means in plain words, and the verdict on the whole result. */
public enum Grade {
    WEAK(tr("слабо")), BELOW(tr("ниже среднего")), AVERAGE(tr("средне")), GOOD(tr("хорошо")), GREAT(tr("отлично"));

    private final String label;

    Grade(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 1000 points are an ordinary PC of 2020; the steps grow the way the scale does, by multiples. */
    public static Grade of(double points) {
        if (points < 500) return WEAK;
        if (points < 900) return BELOW;
        if (points < 1500) return AVERAGE;
        if (points < 3000) return GOOD;
        return GREAT;
    }

    /** One or two sentences: how good it is overall and, when one part lags behind, which and what helps. */
    public static String verdict(BenchResult r) {
        String head = switch (of(r.total())) {
            case GREAT -> tr("Отличный результат: компьютер быстрый, тяжёлые программы ему по силам.");
            case GOOD -> tr("Хороший результат: компьютер заметно быстрее среднего.");
            case AVERAGE -> tr("Средний результат: повседневные задачи идут без задержек, тяжёлые — медленнее.");
            case BELOW -> tr("Ниже среднего: браузер и документы — нормально, тяжёлые программы будут тормозить.");
            case WEAK -> tr("Слабый результат: компьютер будет медленным даже в повседневных задачах.");
        };
        BenchTest.Block weakest = null;
        BenchTest.Block best = null;
        for (BenchTest.Block b : BenchTest.Block.values()) {
            Double s = r.block(b);
            if (s == null) continue;
            if (weakest == null || s < r.block(weakest)) weakest = b;
            if (best == null || s > r.block(best)) best = b;
        }
        if (weakest == null || weakest == best) return head;
        Grade low = of(r.block(weakest));
        // a part is named only when it really holds the rest back
        if (low.ordinal() >= AVERAGE.ordinal() && of(r.block(best)).ordinal() - low.ordinal() < 2) return head;
        String help = switch (weakest) {
            case CPU -> tr("Проверьте схему питания и охлаждение: перегретый процессор сбрасывает частоту.");
            case RAM -> tr("Если можно, поставьте вторую планку памяти для двухканального режима и включите XMP или EXPO в BIOS.");
            case DISK -> tr("Система на SSD, лучше NVMe, загружается и открывает программы в разы быстрее.");
        };
        return head + " " + tr("Слабое место — {0} ({1}). {2}", weakest.label(), low.label(), help);
    }
}
