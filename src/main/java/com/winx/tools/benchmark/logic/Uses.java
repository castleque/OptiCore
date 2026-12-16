package com.winx.tools.benchmark.logic;

import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;

/** What the measured computer is good for, one line each, like the marks of the internet test. */
public final class Uses {

    public enum Rating {
        GREAT(tr("[ ОТЛИЧНО ]")), GOOD(tr("[ ХОРОШО  ]")), WEAK(tr("[ СЛАБО   ]"));

        private final String mark;

        Rating(String mark) {
            this.mark = mark;
        }

        public String mark() {
            return mark;
        }
    }

    /** @param text a few words on why */
    public record Row(String title, Rating rating, String text) {}

    private Uses() {}

    /** Only the lines whose blocks were measured. */
    public static List<Row> of(BenchResult r) {
        Double cpu = r.block(BenchTest.Block.CPU);
        Double ram = r.block(BenchTest.Block.RAM);
        Double disk = r.block(BenchTest.Block.DISK);
        Double multi = r.tests().stream().filter(t -> t.test() == BenchTest.CPU_MULTI).map(BenchResult.TestResult::score).findFirst().orElse(cpu);
        List<Row> out = new ArrayList<>();
        if (cpu != null && disk != null) {
            double s = Math.min(cpu, disk);
            out.add(row(tr("ПОВСЕДНЕВНЫЕ ЗАДАЧИ"), s, 900, 500,
                    tr("браузер, документы и видео без задержек"), tr("браузер и документы — нормально"), tr("даже браузер может подтормаживать")));
        }
        if (cpu != null && ram != null) {
            out.add(row(tr("ИГРЫ"), Math.min(cpu, ram), 1500, 900,
                    tr("процессор и память не сдерживают видеокарту"), tr("большинство игр пойдут, в тяжёлых упрётся процессор или память"),
                    tr("в новых играх будут тормозить процессор или память")));
        }
        if (multi != null) {
            out.add(row(tr("МОНТАЖ ВИДЕО И 3D"), multi, 3000, 1500,
                    tr("все ядра быстрые, рендер идёт быстро"), tr("справится, но рендер займёт время"), tr("рендер будет идти очень долго")));
        }
        if (ram != null) {
            out.add(row(tr("МНОГО ПРОГРАММ СРАЗУ"), ram, 1500, 900,
                    tr("память быстрая, переключение без задержек"), tr("десятки вкладок и пара программ — без проблем"),
                    tr("медленная память: поможет второй модуль или XMP/EXPO")));
        }
        if (disk != null) {
            out.add(row(tr("ЗАПУСК ПРОГРАММ И ФАЙЛЫ"), disk, 1500, 900,
                    tr("программы и файлы открываются почти сразу"), tr("открывается быстро, большие файлы — с паузой"),
                    tr("программы открываются долго: поможет SSD")));
        }
        return out;
    }

    private static Row row(String title, double score, double great, double good, String greatText, String goodText, String weakText) {
        return score >= great ? new Row(title, Rating.GREAT, greatText)
                : score >= good ? new Row(title, Rating.GOOD, goodText) : new Row(title, Rating.WEAK, weakText);
    }
}
