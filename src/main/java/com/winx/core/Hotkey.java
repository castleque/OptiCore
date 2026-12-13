package com.winx.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * A key or key combination by Windows virtual key code.
 *
 * @param mods bits as RegisterHotKey wants them: 1 Alt, 2 Ctrl, 4 Shift, 8 Win
 */
public record Hotkey(int mods, int vk) {

    public static final int ALT = 1;
    public static final int CTRL = 2;
    public static final int SHIFT = 4;
    public static final int WIN = 8;

    private static final Map<String, Integer> NAMES = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    static {
        NAMES.put("Space", 0x20);
        NAMES.put("Insert", 0x2D);
        NAMES.put("Pause", 0x13);
        NAMES.put("Home", 0x24);
        NAMES.put("End", 0x23);
        NAMES.put("PageUp", 0x21);
        NAMES.put("PageDown", 0x22);
        NAMES.put("`", 0xC0);
        for (int i = 1; i <= 12; i++) NAMES.put("F" + i, 0x6F + i);
        for (char c = 'A'; c <= 'Z'; c++) NAMES.put(String.valueOf(c), (int) c);
        for (char c = '0'; c <= '9'; c++) NAMES.put(String.valueOf(c), (int) c);
    }

    /** "Ctrl+Alt+V"; null when it is not a combination. */
    public static Hotkey parse(String text) {
        if (text == null) return null;
        int mods = 0;
        Integer vk = null;
        for (String p : text.split("\\+")) {
            switch (p.trim().toLowerCase(Locale.ROOT)) {
                case "alt" -> mods |= ALT;
                case "ctrl" -> mods |= CTRL;
                case "shift" -> mods |= SHIFT;
                case "win" -> mods |= WIN;
                default -> {
                    if (vk != null || (vk = NAMES.get(p.trim())) == null) return null;
                }
            }
        }
        return vk == null ? null : new Hotkey(mods, vk);
    }

    /** From a key press in our own window; null for keys that cannot be used (arrows, Enter, Esc…). */
    public static Hotkey of(String keyName, boolean ctrl, boolean alt, boolean shift, boolean win) {
        String name = switch (keyName) {
            case "SPACE" -> "Space";
            case "BACK_QUOTE" -> "`";
            case "PAGE_UP" -> "PageUp";
            case "PAGE_DOWN" -> "PageDown";
            default -> keyName.startsWith("DIGIT") ? keyName.substring(5) : keyName;
        };
        Integer vk = NAMES.get(name);
        return vk == null ? null : new Hotkey((ctrl ? CTRL : 0) | (alt ? ALT : 0) | (shift ? SHIFT : 0) | (win ? WIN : 0), vk);
    }

    /** A letter or digit alone, or with Shift, would fire while the user types. */
    public boolean typed() {
        return (mods & ~SHIFT) == 0 && (vk >= '0' && vk <= 'Z' || vk == 0xC0 || vk == 0x20);
    }

    /** The way the combination is shown and saved, for example "Ctrl+Alt+V". */
    @Override
    public String toString() {
        List<String> p = new ArrayList<>();
        if ((mods & CTRL) != 0) p.add("Ctrl");
        if ((mods & ALT) != 0) p.add("Alt");
        if ((mods & SHIFT) != 0) p.add("Shift");
        if ((mods & WIN) != 0) p.add("Win");
        NAMES.forEach((n, v) -> {
            if (v == vk) p.add(n);
        });
        return String.join("+", p);
    }
}
