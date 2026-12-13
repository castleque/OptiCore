package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import com.winx.core.Format;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.winx.core.L.tr;

/**
 * Windows' own service tools: DISM repairs the store of system files, SFC then repairs the files from it;
 * DISM also removes old versions left by updates. SFC's exit code says little, so its own sentence is read.
 */
public final class Maintenance {

    /** What sfc /scannow said. */
    enum Sfc { CLEAN, REPAIRED, NOT_ALL, STORE_DAMAGED, RESTART_FIRST, BUSY, FAILED, UNKNOWN }

    public enum Mark { OK, WARN, ERROR, DECLINED }

    public record Verdict(Mark mark, String text) {}

    static final String REPAIR_STORE = "dism /online /cleanup-image /restorehealth";
    static final String REPAIR_FILES = "sfc /scannow";
    /** Without /ResetBase: installed updates can still be uninstalled afterwards. */
    static final String CLEAN_STORE = "dism /online /cleanup-image /startcomponentcleanup";
    private static final Verdict DECLINED = new Verdict(Mark.DECLINED, tr("Права администратора не даны — ничего не сделано."));
    private static final Pattern PERCENT = Pattern.compile("(\\d{1,3})(?:[.,]\\d+)?\\s?%");

    private Maintenance() {}

    /** @param step gets a line for the screen about once a second, from another thread */
    public static Verdict repair(AdminScript admin, Consumer<String> step) throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory("opticore-repair-");
        Path store = dir.resolve("store.txt");
        Path files = dir.resolve("files.txt");
        AdminScript.Result r;
        try {
            try (Watch w = new Watch(() -> {
                if (Files.exists(files)) step.accept(tr("Шаг 2 из 2: проверяю системные файлы{0}", percent(files)));
                else if (Files.exists(store)) step.accept(tr("Шаг 1 из 2: проверяю хранилище Windows{0}", percent(store)));
            })) {
                r = admin.runEach(List.of(AdminScript.toFile(REPAIR_STORE, store), AdminScript.toFile(REPAIR_FILES, files)));
            }
            return r.declined() ? DECLINED : verdict(r.ok(0), r.codes().get(0), parseSfc(read(files)));
        } finally {
            delete(store, files, dir);
        }
    }

    /** Cleans the WinSxS folder and compares the free space before and after. */
    public static Verdict cleanStore(AdminScript admin, LongSupplier freeBytes, Consumer<String> step)
            throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory("opticore-store-");
        Path out = dir.resolve("clean.txt");
        long before = freeBytes.getAsLong();
        AdminScript.Result r;
        try {
            try (Watch w = new Watch(() -> {
                if (Files.exists(out)) step.accept(tr("Убираю старые файлы обновлений{0}", percent(out)));
            })) {
                r = admin.runEach(List.of(AdminScript.toFile(CLEAN_STORE, out)));
            }
            if (r.declined()) return DECLINED;
            if (!r.ok(0)) {
                return new Verdict(Mark.ERROR, tr("Windows не закончила уборку ({0}). Перезагрузите компьютер и повторите.", code(r.codes().get(0))));
            }
            return cleaned(freeBytes.getAsLong() - before);
        } finally {
            delete(out, dir);
        }
    }

    static Verdict cleaned(long freed) {
        return new Verdict(Mark.OK, freed < 50L * 1024 * 1024 ? tr("Готово. Лишнего почти не было, места не прибавилось.")
                : tr("Готово. Свободного места стало больше примерно на {0}.", Format.bytes(freed)));
    }

    /** Turns the codes of DISM and SFC into one conclusion in plain words. */
    static Verdict verdict(boolean storeOk, int storeCode, Sfc sfc) {
        Verdict v = switch (sfc) {
            case CLEAN -> new Verdict(Mark.OK, tr("Системные файлы в порядке, повреждений нет."));
            case REPAIRED -> new Verdict(Mark.OK, tr("Нашлись повреждённые системные файлы, Windows их восстановила. Перезагрузите компьютер."));
            case NOT_ALL -> new Verdict(Mark.ERROR, tr("Часть повреждённых файлов Windows восстановить не смогла. Перезагрузите компьютер и повторите; если не поможет, нужна переустановка Windows с сохранением файлов."));
            case STORE_DAMAGED -> new Verdict(Mark.WARN, tr("Явных повреждений нет, но ручаться Windows не может: повреждено её хранилище файлов. Перезагрузите компьютер и повторите."));
            case RESTART_FIRST -> new Verdict(Mark.WARN, tr("Починка не закончена: Windows ждёт перезагрузки. Перезагрузите компьютер и запустите её ещё раз."));
            case BUSY -> new Verdict(Mark.WARN, tr("Windows занята другим обслуживанием, например обновлением. Повторите позже."));
            case FAILED -> new Verdict(Mark.ERROR, tr("Windows не смогла проверить системные файлы. Перезагрузите компьютер и повторите."));
            case UNKNOWN -> new Verdict(Mark.ERROR, tr("Проверка не закончилась или её ответ не удалось прочитать. Повторите после перезагрузки."));
        };
        if (storeOk) return v;
        return new Verdict(v.mark() == Mark.OK ? Mark.WARN : v.mark(), tr("{0} Хранилище файлов Windows починить не удалось ({1}){2}", v.text(), code(storeCode), sourceMissing(storeCode) ? tr(": не получилось скачать исправные файлы, проверьте интернет и повторите.") : "."));
    }

    /** Sentences of sfc.exe in Russian and English; anything else is "unknown", never "fine". */
    static Sfc parseSfc(String output) {
        String s = output.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
        if (has(s, "не может восстановить некоторые", "unable to fix some")) return Sfc.NOT_ALL;
        if (has(s, "не может гарантировать", "cannot guarantee")) return Sfc.STORE_DAMAGED;
        if (has(s, "другая операция обслуживания", "another servicing")) return Sfc.BUSY;
        if (has(s, "максимально допустимое количество", "maximum number of files", "требуется перезагрузка", "requires reboot")) {
            return Sfc.RESTART_FIRST;
        }
        if (has(s, "успешно их восстановила", "successfully repaired")) return Sfc.REPAIRED;
        if (has(s, "не обнаружила нарушений целостности", "did not find any integrity violations")) return Sfc.CLEAN;
        if (has(s, "не может выполнить запрошенную", "could not perform", "запустить службу восстановления", "could not start the repair",
                "необходимы права администратора", "must be an administrator")) return Sfc.FAILED;
        return Sfc.UNKNOWN;
    }

    private static boolean has(String s, String... any) {
        for (String a : any) if (s.contains(a)) return true;
        return false;
    }

    private static boolean sourceMissing(int code) {
        return code == 0x800f081f || code == 0x800f0906 || code == 0x800f0907;
    }

    private static String code(int c) {
        return c == -1 ? tr("не закончилось") : c < 0 ? tr("ошибка 0x{0}", Integer.toHexString(c).toUpperCase(Locale.ROOT)) : tr("код {0}", c);
    }

    private static String percent(Path file) {
        return percent(read(file));
    }

    /** ", 45%" from the last percentage the tool printed, or "…". */
    static String percent(String text) {
        Matcher m = PERCENT.matcher(text);
        String last = null;
        while (m.find()) last = m.group(1);
        return last == null ? "…" : ", " + last + "%";
    }

    private static String read(Path file) {
        try {
            return Files.exists(file) ? decode(Files.readAllBytes(file)) : "";
        } catch (IOException e) {
            return "";
        }
    }

    /** sfc writes UTF-16 when its output goes to a file, dism the code page of the script (UTF-8). */
    static String decode(byte[] b) {
        for (byte x : b) if (x == 0) return new String(b, StandardCharsets.UTF_16LE);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static void delete(Path... paths) {
        for (Path p : paths) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException e) {
                AppLog.warn("Left in temp: " + p);
            }
        }
    }

    /** Calls something once a second until closed. */
    private static final class Watch implements AutoCloseable {
        private final Thread thread;

        Watch(Runnable tick) {
            thread = new Thread(() -> {
                try {
                    while (true) {
                        tick.run();
                        Thread.sleep(1000);
                    }
                } catch (InterruptedException e) {
                    // closed
                }
            }, "maintenance-progress");
            thread.setDaemon(true);
            thread.start();
        }

        @Override
        public void close() {
            thread.interrupt();
            try {
                thread.join(2000); // no late "45%" after the result
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
