package com.winx.tools.benchmark.logic;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 13.0: every number of points says whether it is good, and the result has a verdict. */
class GradeTest {

    private static BenchResult result(double total, Map<String, Double> blocks) {
        return new BenchResult("2026-12-16T10:00:00Z", "M", "cpu", 8, "C:\\", 1024, 3, List.of(), blocks, total, List.of());
    }

    @Test
    void pointsInWords() {
        assertEquals(Grade.WEAK, Grade.of(300));
        assertEquals(Grade.BELOW, Grade.of(700));
        assertEquals(Grade.AVERAGE, Grade.of(1000));
        assertEquals(Grade.GOOD, Grade.of(2349));
        assertEquals(Grade.GREAT, Grade.of(3786));
    }

    @Test
    void theWeakPartIsNamedWhenItHoldsTheRestBack() {
        // the numbers of the screenshot: fast processor and disk, ordinary memory
        String v = Grade.verdict(result(2349, Map.of("CPU", 3495.0, "RAM", 979.0, "DISK", 3786.0)));
        assertTrue(v.startsWith("Хороший результат"), v);
        assertTrue(v.contains("Слабое место — RAM (средне)"), v);
        assertTrue(v.contains("двухканального"), v);
    }

    @Test
    void anEvenResultHasNoWeakPart() {
        String v = Grade.verdict(result(1200, Map.of("CPU", 1100.0, "RAM", 1300.0, "DISK", 1250.0)));
        assertTrue(v.startsWith("Средний результат"), v);
        assertFalse(v.contains("Слабое место"), v);
        String hdd = Grade.verdict(result(700, Map.of("CPU", 1200.0, "RAM", 1100.0, "DISK", 90.0)));
        assertTrue(hdd.contains("Слабое место — ДИСК (слабо)"), hdd);
        assertTrue(hdd.contains("SSD"), hdd);
        assertFalse(Grade.verdict(result(2000, Map.of("CPU", 2000.0))).contains("Слабое место"));
    }
}
