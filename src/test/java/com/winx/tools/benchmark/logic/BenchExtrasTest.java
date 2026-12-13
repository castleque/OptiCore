package com.winx.tools.benchmark.logic;

import com.google.gson.Gson;
import com.winx.core.DeviceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 5.3: honesty checks, hardware advice, thread scaling, graphics ramp, report. */
class BenchExtrasTest {

    private static final long GB = 1024L * 1024 * 1024;

    // ------------------------------------------------------------ frequency and power

    @Test
    void steadyClockGivesNoWarning() {
        assertNull(FreqWatch.verdict(List.of(4500.0, 4500.0, 4400.0, 4450.0, 4400.0, 4300.0, 4350.0, 4400.0)));
    }

    @Test
    void fallingClockIsReported() {
        String w = FreqWatch.verdict(List.of(4500.0, 4600.0, 4500.0, 4400.0, 3500.0, 3000.0, 2900.0, 3000.0, 2950.0, 6000.0));
        assertNotNull(w);
        assertTrue(w.contains("4600"), w);
        assertTrue(w.contains("2975") || w.contains("3000"), w); // one spike in the tail does not count
    }

    @Test
    void tooFewSamplesSayNothing() {
        assertNull(FreqWatch.verdict(List.of(4500.0, 2000.0)));
    }

    @Test
    void powerSchemeFromRussianAndEnglishOutput() {
        String[] ru = PowerInfo.parseScheme("GUID схемы питания: 381b4222-f694-41f0-9685-ff5bb260df2e  (Сбалансированная)");
        assertEquals(PowerInfo.BALANCED_PLAN, ru[0]);
        assertEquals("Сбалансированная", ru[1]);
        String[] en = PowerInfo.parseScheme("Power Scheme GUID: A1841308-3541-4FAB-BC81-F71556F20B4A  (Power saver)");
        assertEquals(PowerInfo.SAVER_PLAN, en[0]);
        assertNull(PowerInfo.parseScheme("garbage")[0]);
        assertEquals("Высокая производительность", PowerInfo.planName(PowerInfo.HIGH_PLAN, "x"));
        assertEquals("Моя схема", PowerInfo.planName("11111111-2222-3333-4444-555555555555", "Моя схема"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void powerWarnings() {
        assertNull(new PowerInfo("Сбалансированная", PowerInfo.Mode.BALANCED, false, false).warning());
        assertNull(new PowerInfo("Сбалансированная", null, false, false).warning());
        assertNotNull(new PowerInfo("Экономия энергии", null, true, false).warning());
        assertNotNull(new PowerInfo("Сбалансированная", PowerInfo.Mode.EFFICIENCY, false, false).warning());
        assertTrue(new PowerInfo("x", PowerInfo.Mode.PERFORMANCE, false, true).warning().contains("экономия заряда"));
        assertEquals(PowerInfo.Mode.EFFICIENCY, PowerInfo.modeOf("961CC777-2547-4F9D-8174-7D86181B8A7A"));
        assertEquals(PowerInfo.Mode.BALANCED, PowerInfo.modeOf("00000000-0000-0000-0000-000000000000"));
        assertNull(PowerInfo.modeOf("12345678-0000-0000-0000-000000000000"));
    }

    @Test
    void cooldownCountsOnlyWhereItPauses() {
        var all = BenchmarkRunner.Options.quick(EnumSet.allOf(BenchTest.class), 4, "C:\\");
        assertEquals(0, all.pauses());
        assertEquals(60, all.withCooldown(30).pauses()); // between the CPU tests and after them
        var cpuOnly = BenchmarkRunner.Options.quick(EnumSet.of(BenchTest.CPU_SINGLE, BenchTest.CPU_MULTI), 4, "C:\\");
        assertEquals(30, cpuOnly.withCooldown(30).pauses());
        var diskOnly = BenchmarkRunner.Options.quick(EnumSet.of(BenchTest.DISK_READ), 4, "C:\\");
        assertEquals(0, diskOnly.withCooldown(30).pauses());
        assertEquals(all.estimateSec() + 60, all.withCooldown(30).estimateSec(), 1e-9);
    }

    @Test
    void oldHistoryWithoutWarningsStillReads() {
        String json = "{\"time\":\"2026-01-01T00:00:00Z\",\"mode\":\"X\",\"tests\":[],\"blocks\":{},\"total\":1,\"skipped\":[]}";
        BenchResult r = new Gson().fromJson(json, BenchResult.class);
        assertNotNull(r.warnings());
        assertTrue(r.warnings().isEmpty());
    }

    // ------------------------------------------------------------ hardware

    static final String THIS_LAPTOP = """
            {"memory":{"BankLabel":"P0 CHANNEL B","DeviceLocator":"DIMM 0","Capacity":34359738368,"Speed":4800,
             "ConfiguredClockSpeed":4800,"SMBIOSMemoryType":34,"Manufacturer":"A-DATA Technology"},
             "arrays":{"MemoryDevices":2},
             "disks":[{"DeviceId":"1","FriendlyName":"USB DISK 2.0","Media":"Unspecified","Bus":"USB","Health":"Healthy","Size":62026416128},
                      {"DeviceId":"0","FriendlyName":"YMTC PC41Q-1TB-B","Media":"SSD","Bus":"NVMe","Health":"Healthy","Size":1024209543168}],
             "system":0,"chassis":10,"computer":{"Manufacturer":"Firebat Computer","Model":"Huan 16B Air","PCSystemType":2},
             "batteries":1}""";

    @Test
    void parsesModulesDisksAndSystemDisk() {
        HardwareReport hw = HardwareReport.parse(THIS_LAPTOP);
        assertEquals(1, hw.modules().size());
        assertEquals("P0 CHANNEL B DIMM 0", hw.modules().get(0).slot());
        assertEquals("DDR5", hw.modules().get(0).type());
        assertEquals(2, hw.slots());
        assertTrue(hw.singleChannel());
        assertEquals("NVMe SSD", hw.systemDisk().kind());
        assertEquals("USB", hw.disks().get(0).kind());
        assertFalse(hw.disks().get(0).system());
        assertEquals(DeviceType.LAPTOP, hw.device());
        assertEquals("Firebat Computer Huan 16B Air", hw.model());
        assertTrue(hw.laptop());
    }

    @Test
    void desktopByChassisEvenWithUpsBattery() {
        HardwareReport hw = HardwareReport.parse("{\"chassis\":[3],\"computer\":{\"Manufacturer\":\"System manufacturer\","
                + "\"Model\":\"System Product Name\",\"PCSystemType\":1},\"batteries\":1}");
        assertEquals(DeviceType.DESKTOP, hw.device());
        assertEquals("", hw.model());
        assertFalse(hw.laptop());
    }

    @Test
    void numericMediaAndBrokenJsonAreSafe() {
        HardwareReport hw = HardwareReport.parse("{\"disks\":{\"DeviceId\":\"0\",\"FriendlyName\":\"WD\",\"Media\":3,\"Bus\":11,\"Size\":1}, \"system\":\"0\"}");
        assertEquals("HDD", hw.systemDisk().kind());
        assertEquals("SATA", hw.systemDisk().bus());
        assertTrue(HardwareReport.parse("not json").disks().isEmpty());
    }

    private static HardwareReport hw(List<HardwareReport.Module> m, int slots, long total, double used,
                                     List<HardwareReport.Disk> disks, List<String> gpus, double free, boolean laptop) {
        return new HardwareReport("CPU", 4, 8, m, slots, total, used, disks, gpus, free,
                laptop ? DeviceType.LAPTOP : DeviceType.DESKTOP, laptop ? "Firebat Huan 16B Air" : "");
    }

    private static HardwareReport.Module module(long gb, int speed, int now) {
        return new HardwareReport.Module("DIMM", gb * GB, speed, now, "DDR4", "");
    }

    private static HardwareReport.Disk ssd(boolean system) {
        return new HardwareReport.Disk("SSD", "SSD", "NVMe", "Healthy", 512 * GB, system);
    }

    private static List<String> titles(List<UpgradeAdvisor.Advice> a) {
        return a.stream().map(UpgradeAdvisor.Advice::title).toList();
    }

    @Test
    void advisesSecondModuleForThisLaptop() {
        HardwareReport parsed = HardwareReport.parse(THIS_LAPTOP);
        HardwareReport hw = hw(parsed.modules(), parsed.slots(), 32 * GB, 48, parsed.disks(),
                List.of("NVIDIA GeForce RTX 5050 Laptop GPU", "AMD Radeon 780M Graphics"), 75, true);
        List<UpgradeAdvisor.Advice> a = UpgradeAdvisor.advise(hw, null, null);
        assertEquals(UpgradeAdvisor.Level.IMPORTANT, a.get(0).level());
        assertTrue(a.get(0).title().contains("одноканальном"));
        assertTrue(titles(a).contains("Две видеокарты"));
        assertFalse(titles(a).contains("Узких мест не видно"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void hddAndLittleMemoryAreCritical() {
        HardwareReport hw = hw(List.of(module(4, 2400, 2400), module(4, 2400, 2400)), 2, 8 * GB, 85,
                List.of(new HardwareReport.Disk("WD", "HDD", "SATA", "Healthy", 1000 * GB, true)), List.of(), 50, false);
        List<UpgradeAdvisor.Advice> a = UpgradeAdvisor.advise(hw, null, null);
        assertEquals(UpgradeAdvisor.Level.CRITICAL, a.get(0).level());
        assertTrue(titles(a).contains("Windows стоит на жёстком диске (HDD)"));
        assertTrue(a.stream().anyMatch(x -> x.title().startsWith("8 GB") && x.level() == UpgradeAdvisor.Level.IMPORTANT));
        assertFalse(titles(a).contains("Память работает в одноканальном режиме"));
    }

    @Test
    void slowMemoryOnDesktopSuggestsXmp() {
        HardwareReport hw = hw(List.of(module(16, 3600, 2133), module(16, 3600, 2133)), 4, 32 * GB, 30,
                List.of(ssd(true)), List.of(), 50, false);
        UpgradeAdvisor.Advice slow = UpgradeAdvisor.advise(hw, null, null).stream()
                .filter(x -> x.title().contains("медленнее")).findFirst().orElseThrow();
        assertTrue(slow.text().contains("XMP"));
    }

    @Test
    void healthyPcGetsOk() {
        HardwareReport hw = hw(List.of(module(16, 3200, 3200), module(16, 3200, 3200)), 2, 32 * GB, 30,
                List.of(ssd(true)), List.of("GPU"), 50, false);
        List<UpgradeAdvisor.Advice> a = UpgradeAdvisor.advise(hw, null, new PowerInfo("Сбалансированная", null, false, false));
        assertEquals(List.of("Узких мест не видно"), titles(a));
    }

    @Test
    void failingDiskAndFullSystemDrive() {
        HardwareReport hw = hw(List.of(module(8, 3200, 3200), module(8, 3200, 3200)), 2, 16 * GB, 30,
                List.of(new HardwareReport.Disk("Old", "SSD", "SATA", "Warning", 256 * GB, true)), List.of(), 4, false);
        List<UpgradeAdvisor.Advice> a = UpgradeAdvisor.advise(hw, null, null);
        assertTrue(titles(a).contains("Диск сообщает о проблемах: Old"));
        assertTrue(titles(a).contains("На системном диске мало места"));
    }

    // ------------------------------------------------------------ scaling

    @Test
    void threadCountsIncludeCoresAndAll() {
        assertEquals(List.of(1, 2, 4, 8, 16), ScalingTest.counts(8, 16));
        assertEquals(List.of(1, 2, 4, 6, 8, 12), ScalingTest.counts(6, 12));
        assertEquals(List.of(1), ScalingTest.counts(1, 1));
    }

    @Test
    void scalingVerdict() {
        List<ScalingTest.Step> s = new ArrayList<>();
        double base = 1000;
        double[] pts = {1000, 1950, 3800, 7200, 9000};
        int[] n = {1, 2, 4, 8, 16};
        for (int i = 0; i < n.length; i++) s.add(ScalingTest.step(n[i], pts[i], base));
        assertEquals(90.0, s.get(3).efficiency(), 0.01);
        assertEquals(9.0, s.get(4).speedup(), 0.001);
        String v = ScalingTest.verdict(s, 8);
        assertTrue(v.contains("9,0"), v);
        assertTrue(v.contains("25%"), v); // 7200 -> 9000 from SMT
        assertFalse(v.contains("охлаждение"), v);

        List<ScalingTest.Step> poor = List.of(ScalingTest.step(1, 1000, 1000), ScalingTest.step(8, 3000, 1000));
        assertTrue(ScalingTest.verdict(poor, 8).contains("охлаждение"));
    }

    // ------------------------------------------------------------ graphics

    @Test
    void gpuRampGrowsUntilFramesDrop() {
        GpuRamp r = new GpuRamp(100);
        assertEquals(GpuRamp.START, r.count());
        r.measured(60);
        assertEquals(14, r.count());
        r.measured(59);
        int last = r.count();
        r.measured(40);
        assertTrue(r.done());
        GpuRamp.Result res = r.result("t", "GPU");
        assertEquals(14, res.objects());
        assertEquals(1400, res.triangles());
        assertEquals(40, res.fpsAtLimit());
        assertFalse(res.capped());
        assertTrue(last > 14);
    }

    @Test
    void gpuRampStopsAtTheCap() {
        GpuRamp r = new GpuRamp(1);
        while (!r.done()) r.measured(60);
        assertEquals(GpuRamp.MAX, r.result("t", "").objects());
        assertTrue(r.result("t", "").capped());
    }

    // ------------------------------------------------------------ report

    @Test
    void reportHasScoresWarningsAndAdvice() {
        BenchResult.TestResult t = new BenchResult.TestResult(BenchTest.DISK_RANDOM_Q32, 120000, 2400, "");
        BenchResult r = new BenchResult("2026-12-11T10:00:00Z", "ПОЛНЫЙ", "CPU", 16, "C:\\", 1024, 3, List.of(t),
                Map.of("DISK", 2400.0), 2400, List.of(), List.of("Частота упала"));
        HardwareReport parsed = HardwareReport.parse(THIS_LAPTOP);
        HardwareReport hw = hw(parsed.modules(), 2, 32 * GB, 40, parsed.disks(), List.of("GPU"), 70, true);
        String text = BenchReport.text(r, hw, UpgradeAdvisor.advise(hw, r, null), null, "v5.3");
        assertTrue(text.startsWith("OptiCore v5.3"), text);
        assertTrue(text.contains("ОБЩИЙ БАЛЛ: 2400"), text);
        assertTrue(text.contains("4K ОЧЕРЕДЬ 32"), text);
        assertTrue(text.contains("[ !! ] Частота упала"), text);
        assertTrue(text.contains("одноканальный режим"), text);
        assertTrue(text.contains("ЧТО УЛУЧШИТЬ"), text);
        assertTrue(text.contains("Тип: Ноутбук · Firebat Huan 16B Air"), text);
    }
}
