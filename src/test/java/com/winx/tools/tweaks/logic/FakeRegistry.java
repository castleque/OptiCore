package com.winx.tools.tweaks.logic;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** A registry in memory. Keys are case-insensitive like the real one. */
final class FakeRegistry implements Registry {

    final Map<String, Object> values = new LinkedHashMap<>();
    final Set<String> keys = new HashSet<>();
    private final Map<String, String> names = new java.util.HashMap<>();
    boolean hklmReadOnly;

    private static String k(Hive h, String key) {
        return (h + "\\" + key).toLowerCase();
    }

    @Override public Object get(Hive hive, String key, String name) {
        return values.get(k(hive, key) + "|" + name.toLowerCase());
    }

    @Override public boolean keyExists(Hive hive, String key) {
        return keys.contains(k(hive, key));
    }

    @Override public Map<String, Object> values(Hive hive, String key) {
        Map<String, Object> out = new LinkedHashMap<>();
        String prefix = k(hive, key) + "|";
        values.forEach((n, v) -> {
            if (n.startsWith(prefix)) out.put(names.getOrDefault(n, n.substring(prefix.length())), v);
        });
        return out;
    }

    @Override public void set(Hive hive, String key, String name, Object value) {
        if (hive == Hive.HKLM && hklmReadOnly) throw new IllegalStateException("access denied");
        String path = k(hive, key);
        // parents exist too
        String[] parts = path.split("\\\\");
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) keys.add(sb.append('\\').append(parts[i]).toString());
        values.put(path + "|" + name.toLowerCase(), value);
        names.put(path + "|" + name.toLowerCase(), name);
    }

    @Override public void delete(Hive hive, String key, String name) {
        if (hive == Hive.HKLM && hklmReadOnly) throw new IllegalStateException("access denied");
        values.remove(k(hive, key) + "|" + name.toLowerCase());
    }

    @Override public void deleteKey(Hive hive, String key) {
        String path = k(hive, key);
        if (keys.stream().anyMatch(x -> x.startsWith(path + "\\"))) throw new IllegalStateException("has subkeys");
        keys.remove(path);
        values.keySet().removeIf(n -> n.startsWith(path + "|"));
    }
}
