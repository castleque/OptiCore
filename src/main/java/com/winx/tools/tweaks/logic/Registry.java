package com.winx.tools.tweaks.logic;

/**
 * The Windows registry, as far as tweaks need it. {@link WinRegistry} is the real one; tests use a map.
 * Values are Integer (REG_DWORD), String (REG_SZ) or byte[] (REG_BINARY).
 */
public interface Registry {

    enum Hive {
        HKCU("HKCU"), HKLM("HKLM");

        private final String shortName;

        Hive(String shortName) {
            this.shortName = shortName;
        }

        public String shortName() {
            return shortName;
        }
    }

    /** The value, or null when it (or its key) does not exist. {@code name} "" is the key's default value. */
    Object get(Hive hive, String key, String name);

    boolean keyExists(Hive hive, String key);

    /** All values of a key, name → value; empty when the key is not there. */
    java.util.Map<String, Object> values(Hive hive, String key);

    /** Creates the key and its parents when needed. */
    void set(Hive hive, String key, String name, Object value);

    /** Deletes a value; nothing happens when it is not there. */
    void delete(Hive hive, String key, String name);

    /** Deletes a key that has no subkeys; nothing happens when it is not there. */
    void deleteKey(Hive hive, String key);
}
