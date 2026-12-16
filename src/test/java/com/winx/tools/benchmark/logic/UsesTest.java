package com.winx.tools.benchmark.logic;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 13.4: short lines on what the computer is good for, with a mark each. */
class UsesTest {

    private static BenchResult result(Map<String, Double> blocks) {
        return new BenchResult("2026-12-16T10:00:00Z", "M", "cpu", 8, "C:\\", 1024, 3, List.of(), blocks, 0, List.of());
    }

    @Test
    void theScreenshotComputer() {
        List<Uses.Row> rows = Uses.of(result(Map.of("CPU", 3495.0, "RAM", 979.0, "DISK", 3786.0)));
        assertEquals(List.of("ПОВСЕДНЕВНЫЕ ЗАДАЧИ", "ИГРЫ", "МОНТАЖ ВИДЕО И 3D", "МНОГО ПРОГРАММ СРАЗУ", "ЗАПУСК ПРОГРАММ И ФАЙЛЫ"),
                rows.stream().map(Uses.Row::title).toList());
        assertEquals(List.of(Uses.Rating.GREAT, Uses.Rating.GOOD, Uses.Rating.GREAT, Uses.Rating.GOOD, Uses.Rating.GREAT),
                rows.stream().map(Uses.Row::rating).toList());
    }

    @Test
    void onlyMeasuredPartsGetALine() {
        List<Uses.Row> rows = Uses.of(result(Map.of("DISK", 90.0)));
        assertEquals(1, rows.size());
        assertEquals(Uses.Rating.WEAK, rows.get(0).rating());
        assertTrue(rows.get(0).text().contains("SSD"));
    }
}
