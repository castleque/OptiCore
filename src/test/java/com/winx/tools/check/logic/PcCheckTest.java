package com.winx.tools.check.logic;

import com.winx.core.DeviceType;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.BenchTest;
import com.winx.tools.benchmark.logic.HardwareReport;
import com.winx.tools.benchmark.logic.PowerInfo;
import com.winx.tools.cleaner.logic.DiskSpace;
import com.winx.tools.tweaks.logic.Battery;
import com.winx.tools.tweaks.logic.Devices;
import com.winx.tools.tweaks.logic.Registry;
import com.winx.tools.tweaks.logic.SecurityStatus;
import com.winx.tools.tweaks.logic.Startup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PcCheckTest {

    private static final long GB = 1024L * 1024 * 1024;

    private static HardwareReport hardware(int modules, String media, double freePct, DeviceType type) {
        List<HardwareReport.Module> m = new ArrayList<>();
        for (int i = 0; i < modules; i++) m.add(new HardwareReport.Module("DIMM " + i, 16 * GB, 4800, 4800, "DDR5", "X"));
        return new HardwareReport("CPU", 8, 16, m, 2, modules * 16 * GB, 40,
                List.of(new HardwareReport.Disk("D", media, "NVMe", "Healthy", 1000 * GB, true)), List.of("GPU"), freePct, type, "Model X");
    }

    private static final PowerInfo BALANCED = new PowerInfo("Сбалансированная", PowerInfo.Mode.BALANCED, false, false);
    private static final List<SecurityStatus.Check> SAFE = List.of(new SecurityStatus.Check("Брандмауэр", true, "включён", "x:"));

    private static List<Startup.Entry> startup(int on) {
        List<Startup.Entry> l = new ArrayList<>();
        for (int i = 0; i < on; i++) l.add(new Startup.Entry("P" + i, "c", "w", true, Registry.Hive.HKCU, "k", "P" + i));
        l.add(new Startup.Entry("off", "c", "w", false, Registry.Hive.HKCU, "k", "off"));
        return l;
    }

    private static PcCheck.Facts facts(List<SecurityStatus.Check> sec, List<Devices.Problem> dev, HardwareReport hw, PowerInfo p,
                                       int startup, DiskSpace disk, int uptime, boolean reboot) {
        return new PcCheck.Facts(sec, dev, hw, p, null, startup(startup), disk, uptime, reboot,
                new Battery(80000, 63000, true, 0));
    }

    private static final DiskSpace ROOMY = new DiskSpace("C:", 500 * GB, 1000 * GB);

    @Test
    void healthyComputerGetsNoInventedProblems() {
        PcCheck.Report r = PcCheck.evaluate(facts(SAFE, List.of(), hardware(2, "SSD", 50, DeviceType.LAPTOP), BALANCED, 5, ROOMY, 3, false));
        assertEquals(List.of(), r.findings());
        assertEquals("Всё в порядке — исправлять нечего.", r.headline());
        assertTrue(r.fine().containsAll(List.of("Брандмауэр", "Память", "Состояние дисков", "Свободное место",
                "Устройства и драйверы", "Режим питания", "Батарея (79% ёмкости)", "Автозапуск (5)")), r.fine().toString());
    }

    @Test
    void problemsComeFirstAndLeadToTheRightPlace() {
        PcCheck.Report r = PcCheck.evaluate(facts(
                List.of(new SecurityStatus.Check("SmartScreen", false, "выключен", "windowsdefender://appbrowser")),
                List.of(new Devices.Problem("Ethernet", "", 28, "t"), new Devices.Problem("PCI", "", 28, "t")),
                hardware(1, "SSD", 5, DeviceType.LAPTOP), new PowerInfo("Сбалансированная", PowerInfo.Mode.EFFICIENCY, false, false),
                9, new DiskSpace("C:", 50 * GB, 1000 * GB), 20, false));
        List<String> titles = r.findings().stream().map(PcCheck.Finding::title).toList();
        assertEquals(List.of("SmartScreen", "Мало места на диске C:", "2 устройства без драйвера",
                "Память работает в одноканальном режиме", "Питание настроено на экономию", "С Windows запускается 9 программ",
                "Windows не перезагружалась 20 дней"), titles);
        assertEquals("Найдено: 3 проблемы, 4 совета.", r.headline());
        assertEquals("windowsdefender://appbrowser", r.findings().get(0).action().uri());
        assertEquals("cleaner", r.findings().get(1).action().tool());
        assertEquals("tweaks-devices", r.findings().get(2).action().tool());
        assertEquals("tweaks-power", r.findings().get(4).action().tool());
        assertEquals("tweaks-background", r.findings().get(5).action().tool());
        assertTrue(r.fine().stream().noneMatch(x -> x.equals("Память") || x.equals("Свободное место")), r.fine().toString());
    }

    @Test
    void whatWindowsDidNotAnswerIsUnknownNotFine() {
        PcCheck.Report r = PcCheck.evaluate(new PcCheck.Facts(null, null, null, null, null, null, null, null, null, null));
        assertEquals(6, r.count(PcCheck.Level.UNKNOWN));
        assertEquals(List.of(), r.fine());
        assertEquals("В том, что удалось проверить, проблем нет. Проверить не удалось: 6.", r.headline());
    }

    @Test
    void disabledAndUnpluggedDevicesAreNotProblems() {
        PcCheck.Report r = PcCheck.evaluate(facts(SAFE, List.of(new Devices.Problem("A", "", 22, "t"), new Devices.Problem("B", "", 45, "t")),
                hardware(2, "SSD", 50, DeviceType.DESKTOP), BALANCED, 0, ROOMY, 0, false));
        assertEquals(List.of(), r.findings());
    }

    @Test
    void pendingRestartReplacesTheUptimeAdvice() {
        PcCheck.Report r = PcCheck.evaluate(facts(SAFE, List.of(), hardware(2, "SSD", 50, DeviceType.DESKTOP), BALANCED, 0, ROOMY, 30, true));
        assertEquals(List.of("Обновление Windows ждёт перезагрузки"), r.findings().stream().map(PcCheck.Finding::title).toList());
    }

    private static PcCheck.Report battery(DeviceType type, Battery b) {
        return PcCheck.evaluate(new PcCheck.Facts(SAFE, List.of(), hardware(2, "SSD", 50, type), BALANCED, null, startup(0), ROOMY, 0, false, b));
    }

    @Test
    void wornBatteryIsAdviceForLaptopsOnly() {
        PcCheck.Finding f = battery(DeviceType.LAPTOP, new Battery(80000, 40000, true, 300)).findings().get(0);
        assertEquals("Батарея износилась: осталось 50% ёмкости", f.title());
        assertTrue(f.text().startsWith("Новая держала 80 Wh, сейчас 40 Wh. "), f.text());
        assertEquals(PcCheck.Level.ADVICE, f.level());
        assertEquals(1, battery(DeviceType.LAPTOP, null).count(PcCheck.Level.UNKNOWN));
        assertEquals(List.of(), battery(DeviceType.DESKTOP, null).findings());
    }

    @Test
    void russianPlurals() {
        assertEquals("проблема", PcCheck.plural(21, "проблема", "проблемы", "проблем"));
        assertEquals("проблем", PcCheck.plural(11, "проблема", "проблемы", "проблем"));
        assertEquals("проблем", PcCheck.plural(13, "проблема", "проблемы", "проблем"));
        assertEquals("проблемы", PcCheck.plural(3, "проблема", "проблемы", "проблем"));
    }

    // ------------------------------------------------------------ before and after

    private static BenchResult pass(double cpu, double ram, String... warnings) {
        List<BenchResult.TestResult> tests = List.of(new BenchResult.TestResult(BenchTest.CPU_SINGLE, 1, cpu, ""),
                new BenchResult.TestResult(BenchTest.RAM_BANDWIDTH, 1, ram, ""));
        return new BenchResult("2026-12-12T10:00:00Z", "ЗАМЕР", "CPU", 16, "C:\\", 256, 1, tests,
                Map.of("CPU", cpu, "RAM", ram), (cpu + ram) / 2, List.of(), List.of(warnings));
    }

    private static SpeedMeasure.Run run(double cpu, double ram, boolean battery, String... warnings) {
        return new SpeedMeasure.Run(java.util.Collections.nCopies(SpeedMeasure.PASSES, pass(cpu, ram, warnings)), battery, "план");
    }

    /** CPU points of five passes; memory never changes. */
    private static SpeedMeasure.Run cpu(double... points) {
        return new SpeedMeasure.Run(java.util.Arrays.stream(points).mapToObj(p -> pass(p, 1000)).toList(), false, "план");
    }

    @Test
    void onePassThatFellDoesNotMakeThePcSlower() {
        // real passes of one laptop with nothing changed: the first is cold, another was disturbed
        SpeedMeasure.Verdict v = SpeedMeasure.compare(cpu(2963, 3044, 3014, 3011, 3032), cpu(2648, 2752, 3026, 3047, 3014));
        assertEquals(SpeedMeasure.Change.SAME, v.change(), v.text());
    }

    @Test
    void jumpingResultsAreNotAnAnswer() {
        SpeedMeasure.Verdict v = SpeedMeasure.compare(cpu(1000, 1010, 990, 1005, 1000), cpu(700, 1020, 880, 900, 1000));
        assertEquals(SpeedMeasure.Change.SAME, v.change());
        assertTrue(v.text().contains("плавают"), v.text());
    }

    @Test
    void changedPowerModeIsNamed() {
        SpeedMeasure.Run b = run(1000, 1000, false);
        SpeedMeasure.Run a = new SpeedMeasure.Run(run(1200, 1000, false).passes(), false, "другой");
        assertEquals(List.of("Между замерами поменялось питание: план → другой."), SpeedMeasure.compare(b, a).notes());
    }

    @Test
    void smallDifferenceIsNotCalledFaster() {
        SpeedMeasure.Verdict v = SpeedMeasure.compare(run(1000, 1000, false), run(1040, 980, false));
        assertEquals(SpeedMeasure.Change.SAME, v.change());
        assertTrue(v.text().startsWith("Заметной разницы нет: процессор +4%, память −2%."), v.text());
        assertEquals(List.of(), v.notes());
    }

    @Test
    void realDifferencesAreNamed() {
        assertEquals(SpeedMeasure.Change.FASTER, SpeedMeasure.compare(run(1000, 1000, false), run(1200, 1000, false)).change());
        assertEquals(SpeedMeasure.Change.SLOWER, SpeedMeasure.compare(run(1000, 1000, false), run(800, 1000, false)).change());
        assertEquals(SpeedMeasure.Change.MIXED, SpeedMeasure.compare(run(1000, 1000, false), run(1200, 800, false)).change());
    }

    @Test
    void unfairConditionsAreSaid() {
        SpeedMeasure.Verdict v = SpeedMeasure.compare(run(1000, 1000, true), run(1200, 1000, false,
                "Перед тестом процессор уже был занят на 40% — x"));
        assertEquals(2, v.notes().size(), v.notes().toString());
    }

    @Test
    void measureSurvivesARestart(@TempDir Path dir) {
        Path file = dir.resolve("measure.json");
        new SpeedMeasure(file).before(run(1000, 1000, true));
        SpeedMeasure again = new SpeedMeasure(file);
        assertTrue(again.saved().before().onBattery());
        assertNull(again.saved().after());
        again.after(run(1100, 1000, true));
        assertEquals(SpeedMeasure.Change.FASTER,
                SpeedMeasure.compare(new SpeedMeasure(file).saved().before(), new SpeedMeasure(file).saved().after()).change());
        again.before(run(1, 1, false));
        assertNull(new SpeedMeasure(file).saved().after(), "a new «до» starts over");
    }
}
