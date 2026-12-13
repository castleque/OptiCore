package com.winx.core;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Structure;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static com.winx.core.L.tr;

/**
 * Laptop, desktop or something else. Asked from three places, best first:
 * the case type in the BIOS (SMBIOS chassis), the platform role Windows takes from the firmware
 * (the same as {@code Win32_ComputerSystem.PCSystemType}) and, last, whether there is a battery.
 */
public enum DeviceType {
    LAPTOP(tr("Ноутбук")),
    TABLET(tr("Планшет")),
    DESKTOP(tr("Настольный ПК")),
    ALL_IN_ONE(tr("Моноблок")),
    MINI_PC(tr("Мини-ПК")),
    SERVER(tr("Сервер")),
    UNKNOWN(tr("Компьютер"));

    private final String label;

    DeviceType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Runs on a battery and is carried around: power, heat and upgrade advice differ. */
    public boolean portable() {
        return this == LAPTOP || this == TABLET;
    }

    /**
     * SMBIOS chassis type (Win32_SystemEnclosure.ChassisTypes) to a device type; UNKNOWN for codes
     * that say nothing ("Other", "Unknown", "Main server chassis" on a home board and the like).
     */
    public static DeviceType ofChassis(int code) {
        return switch (code) {
            case 8, 9, 10, 14, 31, 32 -> LAPTOP;       // portable, laptop, notebook, sub notebook, convertible, detachable
            case 11, 30 -> TABLET;                     // hand held, tablet
            case 3, 4, 5, 6, 7, 15, 16, 24 -> DESKTOP; // desktop, low profile, pizza box, mini tower, tower, space-saving, lunch box, sealed
            case 13 -> ALL_IN_ONE;
            case 34, 35, 36 -> MINI_PC;                // embedded PC, mini PC, stick PC
            case 17, 23, 28 -> SERVER;                 // main server chassis, rack mount, blade
            default -> UNKNOWN;
        };
    }

    /** Win32_ComputerSystem.PCSystemType / POWER_PLATFORM_ROLE to a device type. */
    public static DeviceType ofPlatformRole(int role) {
        return switch (role) {
            case 2 -> LAPTOP;           // mobile
            case 8 -> TABLET;           // slate
            case 1, 3, 6 -> DESKTOP;    // desktop, workstation, appliance PC
            case 4, 5, 7 -> SERVER;     // enterprise server, SOHO server, performance server
            default -> UNKNOWN;
        };
    }

    /**
     * @param chassis      SMBIOS chassis codes, may be empty
     * @param platformRole PCSystemType, 0 when unknown
     * @param battery      a system battery is present (a UPS is not one)
     */
    public static DeviceType decide(int[] chassis, int platformRole, boolean battery) {
        if (chassis != null) {
            for (int c : chassis) {
                DeviceType t = ofChassis(c);
                if (t != UNKNOWN) return t;
            }
        }
        DeviceType r = ofPlatformRole(platformRole);
        if (r != UNKNOWN) return r;
        return battery ? LAPTOP : UNKNOWN;
    }

    /** "Ноутбук · Firebat Computer Huan 16B Air"; the model is left out when the BIOS has none. */
    public static String describe(DeviceType t, String maker, String model) {
        String m = model(maker, model);
        return m.isEmpty() ? t.label() : t.label() + " · " + m;
    }

    /** Maker and model, without the placeholders board makers leave in the BIOS. */
    public static String model(String maker, String model) {
        String a = clean(maker);
        String b = clean(model);
        if (!a.isEmpty() && b.toLowerCase(Locale.ROOT).startsWith(a.toLowerCase(Locale.ROOT))) a = "";
        return (a + " " + b).strip();
    }

    /** Makers leave placeholders like "To be filled by O.E.M." in the BIOS. They count as no name. */
    private static String clean(String s) {
        if (s == null) return "";
        String t = s.strip();
        String l = t.toLowerCase(Locale.ROOT);
        if (l.isEmpty() || l.contains("to be filled") || l.contains("default string") || l.contains("system product name")
                || l.contains("system manufacturer") || l.equals("o.e.m.") || l.equals("oem") || l.equals("unknown")
                || l.equals("not applicable") || l.equals("none")) {
            return "";
        }
        return t;
    }

    // ------------------------------------------------------------ fast detection, no WMI

    private interface PowrProf extends Library {
        int PowerDeterminePlatformRoleEx(int version);
    }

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

    /** Platform role and battery: a few microseconds, good for start-up. {@link #decide} with chassis is better. */
    public static DeviceType detectFast() {
        if (Os.LINUX) return decide(linuxChassis(), 0, hasBattery());
        return decide(new int[0], platformRole(), hasBattery());
    }

    private static int[] linuxChassis() {
        String code = read(Path.of("/sys/class/dmi/id/chassis_type"));
        return code.matches("\\d{1,3}") ? new int[]{Integer.parseInt(code)} : new int[0];
    }

    /** A battery of the computer itself, not of a mouse or a headset. */
    private static boolean linuxBattery() {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Path.of("/sys/class/power_supply"))) {
            for (Path p : ds) {
                if (read(p.resolve("type")).equals("Battery") && !read(p.resolve("scope")).equals("Device")) return true;
            }
        } catch (IOException e) {
            // no such folder: no battery
        }
        return false;
    }

    private static String read(Path p) {
        try {
            return Files.readString(p).strip();
        } catch (IOException e) {
            return "";
        }
    }

    /** POWER_PLATFORM_ROLE_V2; 0 when unknown. */
    public static int platformRole() {
        if (Os.LINUX) return 0;
        try {
            return Native.load("powrprof", PowrProf.class).PowerDeterminePlatformRoleEx(2);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return 0;
        }
    }

    /** BatteryFlag 128 = no system battery, 255 = unknown. */
    public static boolean hasBattery() {
        if (Os.LINUX) return linuxBattery();
        try {
            PowerStatus s = new PowerStatus();
            if (!Native.load("kernel32", Kernel32Ext.class).GetSystemPowerStatus(s)) return false;
            int flag = s.batteryFlag & 0xFF;
            return flag != 128 && flag != 255;
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return false;
        }
    }
}
