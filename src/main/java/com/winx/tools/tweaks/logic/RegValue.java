package com.winx.tools.tweaks.logic;

import java.util.Arrays;
import java.util.Objects;

/**
 * One registry value a tweak sets.
 *
 * @param on        the value when the tweak is on
 * @param off       the value to write when the tweak is turned off and OptiCore has no saved original;
 *                  null = delete the value (Windows then uses its default)
 * @param whenMissing how Windows behaves when the value is not there, to tell the current state; null = "off"
 * @param ownKey    a key that exists only because of this tweak: deleted when the tweak is turned off and
 *                  the key was not there before (e.g. the classic context menu); null = none
 */
public record RegValue(Registry.Hive hive, String key, String name, Object on, Object off, Object whenMissing, String ownKey) {

    public static RegValue dword(Registry.Hive hive, String key, String name, int on, Integer off, Integer whenMissing) {
        return new RegValue(hive, key, name, on, off, whenMissing, null);
    }

    public static RegValue string(Registry.Hive hive, String key, String name, String on, String off, String whenMissing) {
        return new RegValue(hive, key, name, on, off, whenMissing, null);
    }

    public boolean admin() {
        return admin(hive, key);
    }

    /** HKLM, and the user's own Policies key: ordinary programs may only read that one. */
    static boolean admin(Registry.Hive hive, String key) {
        return hive == Registry.Hive.HKLM || key.toLowerCase(java.util.Locale.ROOT).startsWith("software\\policies\\");
    }

    /** The value Windows acts on: the stored one, or {@link #whenMissing}. */
    public Object effective(Object stored) {
        return stored != null ? stored : whenMissing;
    }

    public boolean isOn(Object stored) {
        return same(effective(stored), on);
    }

    static boolean same(Object a, Object b) {
        if (a instanceof byte[] x && b instanceof byte[] y) return Arrays.equals(x, y);
        if (a instanceof Number x && b instanceof Number y) return x.longValue() == y.longValue();
        if (a instanceof String x && b instanceof String y) return x.trim().equalsIgnoreCase(y.trim());
        return Objects.equals(a, b);
    }

    /** "HKCU\Software\…\Advanced → HideFileExt". */
    public String path() {
        return hive.shortName() + "\\" + key + " → " + (name.isEmpty() ? "(по умолчанию)" : name);
    }
}
