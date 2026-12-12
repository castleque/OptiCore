package com.winx.tools.tweaks.logic;

import com.winx.core.Elevated;
import com.winx.tools.tweaks.logic.Maintenance.Mark;
import com.winx.tools.tweaks.logic.Maintenance.Sfc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Nothing here runs dism or sfc: the administrator launcher is replaced. */
class MaintenanceTest {

    @TempDir Path dir;

    /** The sentences as they stand in sfc.exe.mui of Windows 11, Russian and English. */
    @Test
    void sfcSentencesAreUnderstood() {
        assertEquals(Sfc.CLEAN, Maintenance.parseSfc("\r\n Защита ресурсов Windows не обнаружила нарушений целостности.\r\n"));
        assertEquals(Sfc.REPAIRED, Maintenance.parseSfc("Программа защиты ресурсов Windows обнаружила поврежденные файлы и\r\nуспешно их восстановила."));
        assertEquals(Sfc.NOT_ALL, Maintenance.parseSfc("Программа защиты ресурсов Windows обнаружила поврежденные файлы, но не может\r\nвосстановить некоторые из них."));
        assertEquals(Sfc.STORE_DAMAGED, Maintenance.parseSfc("Функция защиты ресурсов Windows не обнаружила нарушений целостности, но не может "
                + "гарантировать целостность системы, так как метаданные компонентов повреждены."));
        assertEquals(Sfc.RESTART_FIRST, Maintenance.parseSfc("Для завершения восстановления системы требуется перезагрузка. Перезапустите систему Windows и выполните sfc еще раз."));
        assertEquals(Sfc.BUSY, Maintenance.parseSfc("Сейчас выполняется другая операция обслуживания или восстановления. Дождитесь ее завершения и повторно запустите SFC."));
        assertEquals(Sfc.FAILED, Maintenance.parseSfc("Защита ресурсов Windows не может выполнить запрошенную операцию."));
        assertEquals(Sfc.CLEAN, Maintenance.parseSfc("Windows Resource Protection did not find any integrity violations."));
        assertEquals(Sfc.STORE_DAMAGED, Maintenance.parseSfc("Windows Resource Protection did not find any integrity violations but cannot guarantee the integrity of the system"));
        assertEquals(Sfc.NOT_ALL, Maintenance.parseSfc("found corrupt files but was unable to fix some of them."));
        assertEquals(Sfc.UNKNOWN, Maintenance.parseSfc("Der Windows-Ressourcenschutz hat keine Integritätsverletzungen gefunden."));
        assertEquals(Sfc.UNKNOWN, Maintenance.parseSfc(""));
    }

    @Test
    void onlyARealSuccessIsShownAsOne() {
        assertEquals(Mark.OK, Maintenance.verdict(true, 0, Sfc.CLEAN).mark());
        assertEquals(Mark.WARN, Maintenance.verdict(false, 0x800f081f, Sfc.CLEAN).mark());
        assertTrue(Maintenance.verdict(false, 0x800f081f, Sfc.CLEAN).text().contains("0x800F081F): не получилось скачать"));
        assertEquals(Mark.ERROR, Maintenance.verdict(true, 0, Sfc.UNKNOWN).mark());
        assertEquals(Mark.ERROR, Maintenance.verdict(false, -1, Sfc.NOT_ALL).mark());
    }

    @Test
    void progressIsTheLastPercentage() {
        assertEquals(", 62%", Maintenance.percent("[==   20.0%  ]\r[===== 62.3% ==== ]"));
        assertEquals(", 45%", Maintenance.percent("Проверка 44% завершена.\rПроверка 45% завершена."));
        assertEquals("…", Maintenance.percent("Deployment Image Servicing"));
    }

    /** Reads the script like cmd would and leaves behind what dism and sfc leave. */
    private AdminScript fake(List<String> codes, List<byte[]> outputs, List<String> seen) {
        return new AdminScript(1000, (line, ms) -> {
            try {
                Path script = Path.of(line.replace("\"", ""));
                List<String> commands = Files.readAllLines(script).stream().filter(l -> l.contains("cleanup-image") || l.startsWith("sfc")).toList();
                seen.addAll(commands);
                for (int i = 0; i < commands.size(); i++) {
                    Matcher m = Pattern.compile(">\"([^\"]+)\" 2>&1$").matcher(commands.get(i));
                    assertTrue(m.find(), commands.get(i));
                    Files.write(Path.of(m.group(1)), outputs.get(i));
                }
                Files.write(script.resolveSibling(script.getFileName().toString().replace(".cmd", ".out")), codes);
                return 0;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void repairRunsTheStoreFirstAndReadsUtf16() throws Exception {
        List<String> seen = new ArrayList<>();
        Maintenance.Verdict v = Maintenance.repair(fake(List.of("0", "0"), List.of("100.0%".getBytes(StandardCharsets.UTF_8),
                "обнаружила поврежденные файлы и успешно их восстановила".getBytes(StandardCharsets.UTF_16LE)), seen), s -> { });
        assertEquals(Mark.OK, v.mark());
        assertTrue(v.text().contains("восстановила"), v.text());
        assertTrue(seen.get(0).startsWith("dism /online /cleanup-image /restorehealth >"), seen.toString());
        assertTrue(seen.get(1).startsWith("sfc /scannow >"), seen.toString());
        assertEquals(Mark.DECLINED, Maintenance.repair(new AdminScript(1000, (l, ms) -> Elevated.DECLINED), s -> { }).mark());
        assertEquals(Mark.ERROR, Maintenance.repair(new AdminScript(1000, (l, ms) -> -1), s -> { }).mark(), "timed out");
    }

    @Test
    void cleaningSaysHowMuchWasFreedAndKeepsUpdatesRemovable() throws Exception {
        List<String> seen = new ArrayList<>();
        long[] free = {10L << 30};
        AdminScript ok = fake(List.of("0"), List.of(new byte[0]), seen);
        Maintenance.Verdict v = Maintenance.cleanStore(ok, () -> {
            long now = free[0];
            free[0] += 3L << 30;
            return now;
        }, s -> { });
        assertEquals(Mark.OK, v.mark());
        assertTrue(v.text().contains("3"), v.text());
        assertFalse(seen.get(0).toLowerCase().contains("resetbase"));
        assertTrue(Maintenance.cleaned(-5).text().contains("почти не было"));
        assertEquals(Mark.ERROR, Maintenance.cleanStore(fake(List.of("5"), List.of(new byte[0]), seen), () -> 0, s -> { }).mark());
    }

    /** A harmless command in a real cmd: the output must reach a file with spaces and % in its path. */
    @Test
    void outputGoesToTheFile() throws Exception {
        Path out = Files.createDirectory(dir.resolve("a b %TEMP% я")).resolve("o.txt");
        AdminScript real = new AdminScript(20_000, (line, ms) -> {
            try {
                Process p = new ProcessBuilder("cmd.exe", "/c", line).start();
                assertTrue(p.waitFor(ms, TimeUnit.MILLISECONDS));
                return p.exitValue();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        assertEquals(List.of(0, 7), real.runEach(List.of(AdminScript.toFile("echo hello", out), "cmd /c exit 7")).codes());
        assertEquals("hello", Files.readString(out).strip());
    }

    @Test
    void batteryWear() {
        Battery b = new Battery(80080, 63140, true, 0);
        assertEquals(79, b.percent());
        assertFalse(b.worn());
        assertEquals("новая держала 80 Wh, сейчас 63 Wh", b.capacity());
        assertTrue(new Battery(5000, 3400, false, 0).worn());
        assertEquals("", new Battery(5000, 3400, false, 0).capacity());
        assertEquals(100, new Battery(5000, 5200, false, 0).percent());
    }

    @Test
    void timeoutsAreReadInSeconds() {
        assertArrayEquals(new long[]{600, 300}, Power.parseValues("""
                    Минимальная возможная настройка: 0x00000000
                    Максимальная возможная настройка: 0xffffffff
                    Текущий индекс настройки питания от сети: 0x00000258
                    Текущий индекс настройки питания от батарей: 0x0000012c
                """));
    }
}
