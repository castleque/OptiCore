package com.winx.tools.clipboard.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The clipboard history: encrypted on the disk, survives a restart and damage. */
class ClipStoreTest {

    private static final ClipStore.Guard OPEN = new ClipStore.Guard() {
        @Override public byte[] lock(byte[] k) { return k.clone(); }
        @Override public byte[] unlock(byte[] k) { return k.clone(); }
    };

    @TempDir Path dir;

    private ClipStore store() throws Exception {
        return new ClipStore(dir, OPEN);
    }

    private static List<String> texts(ClipStore s) {
        return s.all().stream().map(Clip::text).toList();
    }

    @Test
    void historySurvivesRestartAndIsNotReadableOnDisk() throws Exception {
        ClipStore s = store();
        s.addText("секрет один");
        s.addText("два");
        s.addText("секрет один"); // again: to the top, not twice
        s.addImage("PNG-DATA".getBytes(), 10, 20);
        s.addFiles(List.of("C:\\a.txt", "C:\\b.txt"));
        ClipStore again = store();
        assertEquals(s.all(), again.all());
        assertEquals(List.of("секрет один", "два"), texts(again).stream().filter(java.util.Objects::nonNull).toList());
        Clip image = again.all().get(1);
        assertEquals(ClipKind.IMAGE, image.kind());
        assertEquals("PNG-DATA", new String(again.picture(image.id())));
        try (var all = Files.walk(dir)) {
            for (Path p : all.filter(Files::isRegularFile).toList()) {
                String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                assertFalse(raw.contains("секрет") || raw.contains("PNG-DATA"), p.toString());
            }
        }
    }

    @Test
    void pinnedStaysWhenTheRestIsForgotten() throws Exception {
        ClipStore s = store();
        Clip keep = s.addText("адрес");
        s.addText("мусор");
        Clip img = s.addImage(new byte[]{1}, 1, 1);
        s.pin(keep.id(), true);
        assertEquals(0, s.forget(30));
        assertEquals(2, s.forget(0));
        assertEquals(List.of("адрес"), texts(store()));
        assertTrue(store().all().get(0).pinned());
        assertNull(s.picture(img.id()));
        assertEquals(1, Files.readAllLines(dir.resolve("history.dat")).size(), "deleted texts do not stay in the file");
    }

    @Test
    void aBrokenLineDoesNotLoseTheRest() throws Exception {
        store().addText("цел");
        Files.writeString(dir.resolve("history.dat"), "AAAA\nне base64", StandardOpenOption.APPEND);
        assertEquals(List.of("цел"), texts(store()));
    }

    @Test
    void oldestUnpinnedPicturesGoFirst() throws Exception {
        ClipStore s = store();
        Clip first = s.addImage(new byte[]{0, 0}, 1, 1);
        s.pin(first.id(), true);
        for (int i = 1; i <= ClipStore.MAX_IMAGES + 5; i++) s.addImage(new byte[]{(byte) i, (byte) (i >> 8)}, 1, 1);
        assertEquals(ClipStore.MAX_IMAGES + 1, s.all().size());
        assertTrue(s.all().stream().anyMatch(c -> c.id() == first.id()));
    }

    @Test
    void sorting() {
        assertEquals(ClipKind.LINK, ClipKind.of(" https://github.com/castleque/OptiCore \n"));
        assertEquals(ClipKind.LINK, ClipKind.of("name@example.com"));
        assertEquals(ClipKind.TEXT, ClipKind.of("Смотри: https://example.com там всё есть"));
        assertEquals(ClipKind.TEXT, ClipKind.of("Привет! Как дела? Завтра в 10:00 (у входа)."));
        assertEquals(ClipKind.TEXT, ClipKind.of("Купить:\nмолоко\nхлеб"));
        assertEquals(ClipKind.CODE, ClipKind.of("public int sum(int a, int b) {\n    return a + b;\n}"));
        assertEquals(ClipKind.CODE, ClipKind.of("def f(x):\n    return x"));
        assertEquals(ClipKind.CODE, ClipKind.of("git commit -m \"x\""));
        assertEquals(ClipKind.CODE, ClipKind.of("<div class=\"a\">\n  <b>x</b>\n</div>"));
        assertEquals(ClipKind.CODE, ClipKind.of("SELECT name FROM users WHERE id = 1"));
    }

    @Test
    void pictureFromWindows() throws Exception {
        ByteBuffer b = ByteBuffer.allocate(40 + 2 * 8).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(1).putInt(2).putShort((short) 1).putShort((short) 32).putInt(0);
        b.putInt(40, 0x0000FF); // the lower row first
        b.putInt(44, 0xFF0000);
        var img = WinClipboard.dib(java.util.Arrays.copyOf(b.array(), 48));
        assertEquals(0xFFFF0000, img.getRGB(0, 0));
        assertEquals(0xFF0000FF, img.getRGB(0, 1));
    }
}
