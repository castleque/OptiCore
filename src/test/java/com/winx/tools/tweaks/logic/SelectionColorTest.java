package com.winx.tools.tweaks.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static org.junit.jupiter.api.Assertions.*;

/** The running Windows is replaced: no colour changes on the computer running the tests. */
class SelectionColorTest {

    private static final String KEY = "Control Panel\\Colors";

    @TempDir Path dir;
    private final FakeRegistry reg = new FakeRegistry();

    private TweakEngine engine() {
        return new TweakEngine(reg, new TweakBackup(dir.resolve("b.json")), false, l -> fail("no administrator rights needed"));
    }

    private String shown() {
        String[] s = new String[1];
        SelectionColor.show(reg, (a, b, c) -> s[0] = String.format("%06X %06X %06X", a, b, c));
        return s[0];
    }

    @Test
    void lightGreyAndBack() throws Exception {
        assertEquals("0078D7 FFFFFF 0066CC", shown(), "nothing stored: the Windows colours");
        reg.set(HKCU, KEY, "Hilight", "180 0 180");
        reg.set(HKCU, KEY, "HotTrackingColor", "110 0 110");
        reg.set(HKCU, KEY, "HilightText", "255 255 255");
        Tweak t = SelectionColor.tweak();
        assertTrue(engine().apply(Map.of(t, true)).failed().isEmpty());
        assertEquals("ABABAB 000000 ABABAB", shown());
        assertTrue(engine().apply(Map.of(t, false)).failed().isEmpty());
        assertEquals("B400B4 FFFFFF 6E006E", shown());
        assertFalse(engine().canRevert(t));
    }

    /** 7.6–7.9 saved two values under the same name, 8.0 any colour: the very first colours come back. */
    @Test
    void originalsOfEarlierVersionsStillWork() throws Exception {
        Files.writeString(dir.resolve("b.json"), """
                {"selection-gray":[
                {"hive":"HKCU","key":"Control Panel\\\\Colors","name":"Hilight","type":"sz","value":"180 0 180","keyExisted":true},
                {"hive":"HKCU","key":"Control Panel\\\\Colors","name":"HotTrackingColor","type":"sz","value":"110 0 110","keyExisted":true}]}""");
        reg.set(HKCU, KEY, "Hilight", "90 88 85");
        reg.set(HKCU, KEY, "HotTrackingColor", "90 88 85");
        reg.set(HKCU, KEY, "HilightText", "255 255 255");
        Tweak t = SelectionColor.tweak();
        assertEquals(Tweak.State.OFF, engine().state(t));
        assertTrue(engine().apply(Map.of(t, true)).failed().isEmpty());
        assertEquals(Tweak.State.ON, engine().state(t));
        assertTrue(engine().apply(Map.of(t, false)).failed().isEmpty());
        assertEquals("B400B4 FFFFFF 6E006E", shown());
    }

    @Test
    void colourFormats() {
        assertEquals(0x0078D7, SelectionColor.parse("0 120 215", 1));
        assertEquals(1, SelectionColor.parse("blue", 1));
        assertEquals(0xD77800, SelectionColor.bgr(0x0078D7));
    }
}
