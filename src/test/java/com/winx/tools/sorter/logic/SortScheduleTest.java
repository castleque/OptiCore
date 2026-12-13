package com.winx.tools.sorter.logic;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** The time of the next run and the task for the Windows scheduler. */
class SortScheduleTest {

    // Thursday 10 Dec 2026
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 12, 0);

    @Test
    void dailyRunsTodayOrTomorrow() {
        assertEquals(LocalDateTime.of(2026, 12, 10, 18, 0), SortSchedule.of(null, "18:00").nextRun(NOW));
        assertEquals(LocalDateTime.of(2026, 12, 11, 9, 30), SortSchedule.of(null, "09:30").nextRun(NOW));
        assertEquals(LocalDateTime.of(2026, 12, 11, 12, 0), SortSchedule.of(null, "12:00").nextRun(NOW));
    }

    @Test
    void weeklyRunsOnThatDay() {
        assertEquals(LocalDateTime.of(2026, 12, 14, 9, 0), SortSchedule.of("MONDAY", "09:00").nextRun(NOW));
        assertEquals(LocalDateTime.of(2026, 12, 10, 18, 0), SortSchedule.of("THURSDAY", "18:00").nextRun(NOW));
        assertEquals(LocalDateTime.of(2026, 12, 17, 8, 0), SortSchedule.of("THURSDAY", "08:00").nextRun(NOW));
    }

    @Test
    void describesRunInRussian() {
        assertEquals("пт 11.12 в 09:30", SortSchedule.describeRun(LocalDateTime.of(2026, 12, 11, 9, 30)));
    }

    @Test
    void offersEveryHalfHour() {
        assertEquals(48, SortSchedule.timeChoices().size());
        assertEquals("00:00", SortSchedule.timeChoices().get(0));
        assertEquals("23:30", SortSchedule.timeChoices().get(47));
    }

    @Test
    void taskXmlHasTriggerActionAndCatchUp() {
        String daily = SortSchedule.of(null, "18:00").taskXml("C:\\Apps\\Opti & Co\\OptiCore.exe", LocalDate.of(2026, 12, 10));
        assertTrue(daily.contains("<StartBoundary>2026-12-10T18:00:00</StartBoundary>"));
        assertTrue(daily.contains("<DaysInterval>1</DaysInterval>"));
        assertTrue(daily.contains("<Command>C:\\Apps\\Opti &amp; Co\\OptiCore.exe</Command>"));
        assertTrue(daily.contains("<Arguments>--auto-sort</Arguments>"));
        assertTrue(daily.contains("<StartWhenAvailable>true</StartWhenAvailable>"));
        assertTrue(daily.contains("<RunLevel>LeastPrivilege</RunLevel>"));

        String weekly = SortSchedule.of("WEDNESDAY", "07:00").taskXml("x.exe", LocalDate.of(2026, 12, 10));
        assertTrue(weekly.contains("<Wednesday />"));
        assertTrue(weekly.contains("<WeeksInterval>1</WeeksInterval>"));
        assertFalse(weekly.contains("DaysInterval"));
    }

    @Test
    void sameScheduleCanStartAutomaticCleaning() {
        String xml = SortSchedule.of("SUNDAY", "12:00").taskXml("C:\\Apps\\OptiCore.exe", java.time.LocalDate.of(2026, 12, 10),
                "--auto-clean", "OptiCore: cleaning <caches> & temp");
        org.junit.jupiter.api.Assertions.assertTrue(xml.contains("<Arguments>--auto-clean</Arguments>"));
        org.junit.jupiter.api.Assertions.assertTrue(xml.contains("cleaning &lt;caches&gt; &amp; temp"), "description is escaped");
        org.junit.jupiter.api.Assertions.assertFalse(xml.contains("--auto-sort"));
    }

    @Test
    void dayNamesAreRussianWithoutLocaleData() {
        org.junit.jupiter.api.Assertions.assertEquals("сб 12.12 в 00:00",
                SortSchedule.describeRun(java.time.LocalDateTime.of(2026, 12, 12, 0, 0)));
        org.junit.jupiter.api.Assertions.assertEquals("пн 14.12 в 18:30",
                SortSchedule.describeRun(java.time.LocalDateTime.of(2026, 12, 14, 18, 30)));
    }
}
