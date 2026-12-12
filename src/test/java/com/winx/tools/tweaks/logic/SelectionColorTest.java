package com.winx.tools.tweaks.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static org.junit.jupiter.api.Assertions.*;

/** The running Windows is replaced: no colour changes on the computer running the tests. */
class SelectionColorTest {

    private static final String KEY = "Control Panel\\Colors";

    @TempDir Path dir;
    private final FakeRegistry reg = new FakeRegistry();
    private final List<String> live = new ArrayList<>();

    private SelectionColor colors() {
        TweakEngine engine = new TweakEngine(reg, new TweakBackup(dir.resolve("b.json")), false, l -> fail("no administrator rights needed"));
        return new SelectionColor(reg, engine, (a, b, c) -> live.add(SelectionColor.text(a) + "/" + SelectionColor.text(b) + "/" + SelectionColor.text(c)));
    }

    @Test
    void anyColourShowsAtOnceAndTheFirstOneComesBack() throws Exception {
        reg.set(HKCU, KEY, "Hilight", "180 0 180");
        reg.set(HKCU, KEY, "HotTrackingColor", "110 0 110");
        reg.set(HKCU, KEY, "HilightText", "255 255 255");
        assertFalse(colors().canRevert());
        assertTrue(colors().apply(0x00B7C3));
        assertTrue(colors().apply(0xFFFF00));
        assertEquals("255 255 0", reg.get(HKCU, KEY, "Hilight"));
        assertEquals("255 255 0", reg.get(HKCU, KEY, "HotTrackingColor"));
        assertEquals("0 0 0", reg.get(HKCU, KEY, "HilightText"), "white on yellow cannot be read");
        assertEquals(0xFFFF00, colors().current());
        assertTrue(colors().revert());
        assertEquals("180 0 180/255 255 255/110 0 110", live.get(2));
        assertFalse(colors().canRevert());
    }

    /** 7.6–7.9 saved two values under the same name; the third one joins them. */
    @Test
    void originalsSavedByTheGreyTickStillWork() throws Exception {
        Files.writeString(dir.resolve("b.json"), """
                {"selection-gray":[
                {"hive":"HKCU","key":"Control Panel\\\\Colors","name":"Hilight","type":"sz","value":"180 0 180","keyExisted":true},
                {"hive":"HKCU","key":"Control Panel\\\\Colors","name":"HotTrackingColor","type":"sz","value":"110 0 110","keyExisted":true}]}""");
        reg.set(HKCU, KEY, "Hilight", "90 88 85");
        reg.set(HKCU, KEY, "HotTrackingColor", "90 88 85");
        reg.set(HKCU, KEY, "HilightText", "255 255 255");
        assertTrue(colors().canRevert());
        assertTrue(colors().apply(0xFFFFFF));
        assertEquals("0 0 0", reg.get(HKCU, KEY, "HilightText"));
        assertTrue(colors().revert());
        assertEquals("180 0 180", reg.get(HKCU, KEY, "Hilight"));
        assertEquals("110 0 110", reg.get(HKCU, KEY, "HotTrackingColor"));
        assertEquals("255 255 255", reg.get(HKCU, KEY, "HilightText"));
        assertFalse(colors().canRevert());
    }

    @Test
    void colourFormats() {
        assertEquals(0x0078D7, SelectionColor.parse("0 120 215", 1));
        assertEquals(1, SelectionColor.parse("blue", 1));
        assertEquals(1, SelectionColor.parse(null, 1));
        assertEquals(0xD77800, SelectionColor.bgr(0x0078D7));
    }
}
