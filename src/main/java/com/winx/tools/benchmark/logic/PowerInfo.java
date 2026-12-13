package com.winx.tools.benchmark.logic;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Guid;
import com.winx.core.AppLog;
import com.winx.core.Os;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.winx.core.L.tr;

/**
 * Windows power settings that cut benchmark scores: the power plan, the Windows 11 power mode
 * (the slider "best efficiency … best performance") and battery saver.
 *
 * @param plan        "Сбалансированный", "Экономия энергии", … or the name Windows gives; null if unknown
 * @param mode        power mode slider; null when Windows does not have one
 * @param batterySaver true when battery saver is on
 */
public record PowerInfo(String plan, Mode mode, boolean saverPlan, boolean batterySaver) {

    public enum Mode {
        EFFICIENCY(tr("экономия энергии")), BALANCED(tr("сбалансированный")), PERFORMANCE(tr("производительность"));

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    static final String SAVER_PLAN = "a1841308-3541-4fab-bc81-f71556f20b4a";
    static final String BALANCED_PLAN = "381b4222-f694-41f0-9685-ff5bb260df2e";
    static final String HIGH_PLAN = "8c5e7fda-e8bf-4a96-9a85-a6e23a8c635c";
    static final String ULTIMATE_PLAN = "e9a42b02-d5df-448d-aa00-03f14749eb61";
    static final String OVERLAY_EFFICIENCY = "961cc777-2547-4f9d-8174-7d86181b8a7a";
    static final String OVERLAY_PERFORMANCE = "ded574b5-45a0-4f42-8737-46345c09c238";

    /** A sentence for the screen when the settings slow the test down; null when they do not. */
    public String warning() {
        if (Os.LINUX) return mode == Mode.EFFICIENCY ? tr("Включён режим экономии энергии — процессор ограничен, баллы будут ниже. Выберите сбалансированный или производительный режим в настройках питания.") : null;
        if (batterySaver) return tr("Включена экономия заряда — процессор ограничен, баллы будут заметно ниже. Выключите её на время теста.");
        if (saverPlan) return tr("Схема питания «Экономия энергии» ограничивает процессор — баллы будут ниже. Для теста выберите «Сбалансированная» или «Высокая производительность».");
        if (mode == Mode.EFFICIENCY) return tr("Режим питания Windows стоит на максимальной экономии энергии — процессор ограничен, баллы будут ниже. Поставьте сбалансированный или производительный: Параметры → Система → Питание → Режим питания.");
        return null;
    }

    /** One line for the screen and the report. */
    public String label() {
        if (Os.LINUX) return mode == null ? tr("неизвестно") : tr("режим «{0}»", mode.label());
        String p = plan == null ? tr("схема неизвестна") : tr("схема «{0}»", plan);
        return p + (mode == null ? "" : tr(", режим «{0}»", mode.label())) + (batterySaver ? tr(", экономия заряда") : "");
    }

    /** Asks Windows for the active power plan. */
    public static PowerInfo read() {
        if (Os.LINUX) return new PowerInfo(null, linuxMode(), false, false);
        String guid = null;
        String name = null;
        try {
            Process p = new ProcessBuilder("powercfg", "/getactivescheme").redirectErrorStream(true).start();
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                out = in.readAllBytes();
            }
            if (p.waitFor(5, TimeUnit.SECONDS)) {
                String[] gn = parseScheme(decode(out));
                guid = gn[0];
                name = gn[1];
            } else {
                p.destroyForcibly();
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            AppLog.warn("Power plan unknown: " + e.getMessage());
        }
        return new PowerInfo(planName(guid, name), overlay(), SAVER_PLAN.equals(guid), readBatterySaver());
    }

    /** {guid, name in brackets} from "GUID схемы питания: 381b…  (Сбалансированная)". */
    static String[] parseScheme(String text) {
        Matcher m = Pattern.compile("([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\s*\\(([^)]*)\\)").matcher(text);
        if (m.find()) return new String[]{m.group(1).toLowerCase(Locale.ROOT), m.group(2).strip()};
        m = Pattern.compile("([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})").matcher(text);
        return m.find() ? new String[]{m.group(1).toLowerCase(Locale.ROOT), null} : new String[]{null, null};
    }

    /** The standard plans are recognised by their number: their names depend on the language of Windows. */
    static String planName(String guid, String windowsName) {
        if (guid == null) return null;
        return switch (guid) {
            case SAVER_PLAN -> tr("Экономия энергии");
            case BALANCED_PLAN -> tr("Сбалансированная");
            case HIGH_PLAN -> tr("Высокая производительность");
            case ULTIMATE_PLAN -> tr("Максимальная производительность");
            default -> windowsName == null || windowsName.isBlank() ? tr("своя") : windowsName;
        };
    }

    private static Mode linuxMode() {
        String s = Os.output(5, "powerprofilesctl", "get");
        if (s == null || s.isBlank()) {
            try {
                s = java.nio.file.Files.readString(java.nio.file.Path.of("/sys/firmware/acpi/platform_profile"));
            } catch (java.io.IOException e) {
                return null;
            }
        }
        return linuxMode(s);
    }

    static Mode linuxMode(String profile) {
        return switch (profile.strip()) {
            case "power-saver", "low-power", "quiet" -> Mode.EFFICIENCY;
            case "balanced" -> Mode.BALANCED;
            case "performance", "balanced-performance" -> Mode.PERFORMANCE;
            default -> null;
        };
    }

    static Mode modeOf(String overlayGuid) {
        if (overlayGuid == null) return null;
        return switch (overlayGuid.toLowerCase(Locale.ROOT)) {
            case OVERLAY_EFFICIENCY -> Mode.EFFICIENCY;
            case OVERLAY_PERFORMANCE -> Mode.PERFORMANCE;
            case "00000000-0000-0000-0000-000000000000" -> Mode.BALANCED;
            default -> null;
        };
    }

    /** powercfg writes in the console code page. */
    private static String decode(byte[] b) {
        String utf = new String(b, java.nio.charset.StandardCharsets.UTF_8);
        if (!utf.contains("�")) return utf;
        return new String(b, Charset.forName("IBM866"));
    }

    private interface PowrProf extends Library {
        int PowerGetEffectiveOverlayScheme(Guid.GUID.ByReference scheme);
    }

    private static Mode overlay() {
        try {
            PowrProf pp = Native.load("powrprof", PowrProf.class);
            Guid.GUID.ByReference g = new Guid.GUID.ByReference();
            if (pp.PowerGetEffectiveOverlayScheme(g) != 0) return null;
            return modeOf(g.toGuidString().replaceAll("[{}]", ""));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return null; // Windows 10 and older builds have no power mode
        }
    }

    /** SYSTEM_POWER_STATUS from GetSystemPowerStatus; SystemStatusFlag 1 = battery saver on. */
    @Structure.FieldOrder({"acLineStatus", "batteryFlag", "batteryLifePercent", "systemStatusFlag", "batteryLifeTime", "batteryFullLifeTime"})
    public static class PowerStatus extends Structure {
        public byte acLineStatus;
        public byte batteryFlag;
        public byte batteryLifePercent;
        public byte systemStatusFlag;
        public int batteryLifeTime;
        public int batteryFullLifeTime;
    }

    private interface Kernel32Ext extends Library {
        boolean GetSystemPowerStatus(PowerStatus status);
    }

    private static boolean readBatterySaver() {
        try {
            PowerStatus s = new PowerStatus();
            return Native.load("kernel32", Kernel32Ext.class).GetSystemPowerStatus(s) && s.systemStatusFlag == 1;
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return false;
        }
    }
}
