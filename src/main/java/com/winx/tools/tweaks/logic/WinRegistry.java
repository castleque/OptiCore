package com.winx.tools.tweaks.logic;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinReg;

/** The real registry through JNA, 64-bit view. HKLM writes need administrator rights. */
public final class WinRegistry implements Registry {

    private static WinReg.HKEY root(Hive h) {
        return h == Hive.HKCU ? WinReg.HKEY_CURRENT_USER : WinReg.HKEY_LOCAL_MACHINE;
    }

    @Override
    public Object get(Hive hive, String key, String name) {
        try {
            if (!Advapi32Util.registryKeyExists(root(hive), key)) return null;
            if (!Advapi32Util.registryValueExists(root(hive), key, name)) return null;
            return Advapi32Util.registryGetValue(root(hive), key, name);
        } catch (Win32Exception e) {
            return null; // no right to read it: treat as not there
        }
    }

    @Override
    public boolean keyExists(Hive hive, String key) {
        try {
            return Advapi32Util.registryKeyExists(root(hive), key);
        } catch (Win32Exception e) {
            return false;
        }
    }

    @Override
    public java.util.Map<String, Object> values(Hive hive, String key) {
        try {
            if (!Advapi32Util.registryKeyExists(root(hive), key)) return java.util.Map.of();
            return new java.util.LinkedHashMap<>(Advapi32Util.registryGetValues(root(hive), key));
        } catch (Win32Exception e) {
            return java.util.Map.of();
        }
    }

    @Override
    public void set(Hive hive, String key, String name, Object value) {
        WinReg.HKEY r = root(hive);
        if (!Advapi32Util.registryKeyExists(r, key)) Advapi32Util.registryCreateKey(r, key);
        if (value instanceof Integer i) Advapi32Util.registrySetIntValue(r, key, name, i);
        else if (value instanceof String s) Advapi32Util.registrySetStringValue(r, key, name, s);
        else if (value instanceof byte[] b) Advapi32Util.registrySetBinaryValue(r, key, name, b);
        else throw new IllegalArgumentException("Unsupported registry value: " + value);
    }

    @Override
    public void delete(Hive hive, String key, String name) {
        WinReg.HKEY r = root(hive);
        if (Advapi32Util.registryKeyExists(r, key) && Advapi32Util.registryValueExists(r, key, name)) {
            Advapi32Util.registryDeleteValue(r, key, name);
        }
    }

    @Override
    public void deleteKey(Hive hive, String key) {
        WinReg.HKEY r = root(hive);
        if (Advapi32Util.registryKeyExists(r, key)) Advapi32Util.registryDeleteKey(r, key);
    }
}
