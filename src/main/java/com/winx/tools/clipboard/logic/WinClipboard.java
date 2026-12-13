package com.winx.tools.clipboard.logic;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.BaseTSD;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.W32APIOptions;
import com.winx.core.AppLog;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** Reads what is in the clipboard of Windows, and pastes into the program the user came from. */
public final class WinClipboard {

    /** One of the three is set. */
    public record Content(String text, List<String> files, byte[] png, int width, int height) {}

    private static final int CF_DIB = 8;
    private static final int CF_UNICODETEXT = 13;
    private static final int CF_HDROP = 15;
    private static final long MAX_PICTURE = 200L * 1024 * 1024;

    private interface U extends Library {
        U INSTANCE = Native.load("user32", U.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean OpenClipboard(WinDef.HWND owner);

        boolean CloseClipboard();

        Pointer GetClipboardData(int format);

        boolean IsClipboardFormatAvailable(int format);

        int RegisterClipboardFormat(String name);

        WinDef.HWND GetClipboardOwner();
    }

    private interface K extends Library {
        K INSTANCE = Native.load("kernel32", K.class, W32APIOptions.DEFAULT_OPTIONS);

        Pointer GlobalLock(Pointer h);

        boolean GlobalUnlock(Pointer h);

        BaseTSD.SIZE_T GlobalSize(Pointer h);
    }

    private interface S extends Library {
        S INSTANCE = Native.load("shell32", S.class, W32APIOptions.DEFAULT_OPTIONS);

        int DragQueryFile(Pointer drop, int index, char[] name, int size);
    }

    private WinClipboard() {}

    /** Only a text: a picture is not even read. @return null as in {@link #read()} */
    public static String readText() throws InterruptedException {
        U u = U.INSTANCE;
        if (!u.IsClipboardFormatAvailable(CF_UNICODETEXT) || u.IsClipboardFormatAvailable(CF_HDROP)) return null;
        Content c = read();
        return c == null ? null : c.text();
    }

    /**
     * Waits a little when another program holds the clipboard.
     *
     * @return null when there is nothing to keep: empty, unknown, our own, or marked as private
     */
    public static Content read() throws InterruptedException {
        U u = U.INSTANCE;
        IntByReference pid = new IntByReference();
        WinDef.HWND owner = u.GetClipboardOwner();
        if (owner != null && User32.INSTANCE.GetWindowThreadProcessId(owner, pid) != 0 && pid.getValue() == ProcessHandle.current().pid()) return null;
        boolean open = false;
        for (int i = 0; i < 12 && !(open = u.OpenClipboard(null)); i++) Thread.sleep(30);
        if (!open) return null;
        byte[] dib = null;
        byte[] png = null;
        try {
            if (isPrivate(u)) return null;
            if (u.IsClipboardFormatAvailable(CF_HDROP)) {
                List<String> files = files(u.GetClipboardData(CF_HDROP));
                return files.isEmpty() ? null : new Content(null, files, null, 0, 0);
            }
            if (u.IsClipboardFormatAvailable(CF_UNICODETEXT)) {
                byte[] b = bytes(u.GetClipboardData(CF_UNICODETEXT), (ClipStore.MAX_TEXT + 2) * 2L);
                if (b == null) return null;
                String s = new String(b, java.nio.charset.StandardCharsets.UTF_16LE);
                int end = s.indexOf('\0');
                return new Content(end < 0 ? s : s.substring(0, end), null, null, 0, 0);
            }
            int pngFormat = u.RegisterClipboardFormat("PNG");
            if (u.IsClipboardFormatAvailable(pngFormat)) png = bytes(u.GetClipboardData(pngFormat), MAX_PICTURE);
            if (png == null && u.IsClipboardFormatAvailable(CF_DIB)) dib = bytes(u.GetClipboardData(CF_DIB), MAX_PICTURE);
        } finally {
            u.CloseClipboard();
        }
        try { // without holding the clipboard
            BufferedImage img = png != null ? ImageIO.read(new ByteArrayInputStream(png)) : dib != null ? dib(dib) : null;
            if (img == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return new Content(null, null, out.toByteArray(), img.getWidth(), img.getHeight());
        } catch (IOException | RuntimeException e) {
            AppLog.warn("Unknown picture in the clipboard: " + e.getMessage());
            return null;
        }
    }

    /** Password managers mark what they copy; Windows' own history respects the same marks. */
    private static boolean isPrivate(U u) {
        if (u.IsClipboardFormatAvailable(u.RegisterClipboardFormat("ExcludeClipboardContentFromMonitorProcessing"))) return true;
        if (u.IsClipboardFormatAvailable(u.RegisterClipboardFormat("Clipboard Viewer Ignore"))) return true;
        int may = u.RegisterClipboardFormat("CanIncludeInClipboardHistory");
        if (!u.IsClipboardFormatAvailable(may)) return false;
        byte[] b = bytes(u.GetClipboardData(may), 16);
        return b != null && b.length >= 4 && b[0] == 0;
    }

    /** Names of the copied files. Windows gives the length first, then the name itself. */
    private static List<String> files(Pointer drop) {
        List<String> out = new ArrayList<>();
        if (drop == null) return out;
        int n = S.INSTANCE.DragQueryFile(drop, -1, null, 0);
        for (int i = 0; i < Math.min(n, 2000); i++) {
            char[] name = new char[S.INSTANCE.DragQueryFile(drop, i, null, 0) + 1];
            S.INSTANCE.DragQueryFile(drop, i, name, name.length);
            out.add(new String(name, 0, name.length - 1));
        }
        return out;
    }

    /** Copies the data out of the clipboard memory, or returns null when it is too big. */
    private static byte[] bytes(Pointer h, long max) {
        if (h == null) return null;
        long size = K.INSTANCE.GlobalSize(h).longValue();
        if (size <= 0 || size > max) return null;
        Pointer p = K.INSTANCE.GlobalLock(h);
        if (p == null) return null;
        try {
            return p.getByteArray(0, (int) size);
        } finally {
            K.INSTANCE.GlobalUnlock(h);
        }
    }

    /** A picture as Windows programs copy it: rows from the bottom, 24 or 32 bits. */
    static BufferedImage dib(byte[] b) throws IOException {
        ByteBuffer d = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int header = d.getInt(0);
        int w = d.getInt(4);
        int rows = d.getInt(8);
        int bits = d.getShort(14);
        int compression = d.getInt(16);
        int h = Math.abs(rows);
        if (w <= 0 || h <= 0 || (long) w * h > 100_000_000 || bits != 24 && bits != 32 || compression != 0 && compression != 3) {
            throw new IOException("bits " + bits + " compression " + compression);
        }
        int start = header + (compression == 3 && header == 40 ? 12 : 0);
        int step = (w * bits / 8 + 3) / 4 * 4;
        if (start + (long) step * h > b.length) throw new IOException("cut");
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] line = new int[w];
        for (int y = 0; y < h; y++) {
            int at = start + (rows > 0 ? h - 1 - y : y) * step;
            for (int x = 0; x < w; x++, at += bits / 8) line[x] = (b[at + 2] & 255) << 16 | (b[at + 1] & 255) << 8 | b[at] & 255;
            img.setRGB(0, y, w, 1, line, 0, w);
        }
        return img;
    }

    /** Ctrl+V in the window that was in front before ours. */
    public static void pasteInto(WinDef.HWND target) throws InterruptedException {
        User32 u = User32.INSTANCE;
        if (target == null || !u.IsWindow(target)) return;
        u.SetForegroundWindow(target);
        for (int i = 0; i < 20 && !target.equals(u.GetForegroundWindow()); i++) Thread.sleep(20);
        if (!target.equals(u.GetForegroundWindow())) return; // never type into a window the user did not choose
        // the keys of the combination may still be down
        for (int i = 0; i < 50 && (down(0x10) || down(0x12) || down(0x5B) || down(0x5C) || down(0x0D)); i++) Thread.sleep(20);
        boolean held = down(0x11);
        if (!held) key(0x11, false);
        key(0x56, false);
        key(0x56, true);
        if (!held) key(0x11, true);
    }

    private static boolean down(int vk) {
        return (User32.INSTANCE.GetAsyncKeyState(vk) & 0x8000) != 0;
    }

    /** Presses or releases a key the way a keyboard does. Used to paste into another program. */
    private static void key(int vk, boolean up) {
        WinUser.INPUT in = new WinUser.INPUT();
        in.type = new WinDef.DWORD(WinUser.INPUT.INPUT_KEYBOARD);
        in.input.setType("ki");
        in.input.ki.wVk = new WinDef.WORD(vk);
        in.input.ki.wScan = new WinDef.WORD(0);
        in.input.ki.time = new WinDef.DWORD(0);
        in.input.ki.dwExtraInfo = new BaseTSD.ULONG_PTR(0);
        in.input.ki.dwFlags = new WinDef.DWORD(up ? WinUser.KEYBDINPUT.KEYEVENTF_KEYUP : 0);
        User32.INSTANCE.SendInput(new WinDef.DWORD(1), (WinUser.INPUT[]) in.toArray(1), in.size());
    }
}
