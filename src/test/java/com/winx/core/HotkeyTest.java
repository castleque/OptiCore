package com.winx.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

/** Key combinations as text, and the rule that a held key counts once. */
class HotkeyTest {

    @Test
    void textAndBack() {
        for (String s : new String[]{"Space", "Ctrl+Alt+V", "Ctrl+Shift+F12", "Win+Insert", "Alt+`", "Ctrl+0"}) {
            assertEquals(s, Hotkey.parse(s).toString());
        }
        assertNull(Hotkey.parse("Ctrl"));
        assertNull(Hotkey.parse("Ctrl+Enter"));
        assertNull(Hotkey.parse("A+B"));
        assertNull(Hotkey.parse(null));
        assertEquals(Hotkey.parse("Ctrl+5"), Hotkey.of("DIGIT5", true, false, false, false));
        assertNull(Hotkey.of("ESCAPE", false, false, false, false));
        assertTrue(Hotkey.parse("Space").typed());
        assertTrue(Hotkey.parse("Shift+A").typed());
        assertFalse(Hotkey.parse("F3").typed());
        assertFalse(Hotkey.parse("Ctrl+Space").typed());
    }

    /** Space while typing the name of a file, a held key and other combinations do nothing. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void watchedKeyFiresOncePerPress() throws Exception {
        int[] n = new int[1];
        try (NativeLoop loop = new NativeLoop()) {
            assertTrue(loop.hotkey(9, null, null).get(5, java.util.concurrent.TimeUnit.SECONDS), "the hidden window works");
            var f = NativeLoop.class.getDeclaredField("watched");
            f.setAccessible(true);
            f.set(loop, Hotkey.parse("Space"));
            f = NativeLoop.class.getDeclaredField("onWatched");
            f.setAccessible(true);
            f.set(loop, (Runnable) () -> n[0]++);
            loop.key(0x20, true, 0, 10_000);
            loop.key(0x20, true, 0, 10_030);
            assertEquals(1, n[0], "held down");
            loop.key(0x20, false, 0, 10_060);
            loop.key(0x20, true, Hotkey.CTRL, 11_000);
            loop.key(0x20, false, 0, 11_010);
            assertEquals(1, n[0], "Ctrl+Space is something else");
            loop.key('A', true, 0, 12_000);
            loop.key(0x20, true, 0, 12_200);
            loop.key(0x20, false, 0, 12_250);
            assertEquals(1, n[0], "typing");
            loop.key(0x20, true, 0, 13_500);
            assertEquals(2, n[0]);
        }
    }
}
