package com.winx.tools.preview.logic;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.ptr.PointerByReference;

import java.nio.file.Path;

/**
 * The picture Windows itself draws for a file: a large thumbnail, or the icon. This way formats Java does
 * not read (HEIC, WebP, TIFF, RAW…) show up when Windows knows them.
 *
 * @param argb pixels, premultiplied, row by row
 */
public record ShellImage(int width, int height, int[] argb) {

    private static final Guid.IID I_FACTORY = new Guid.IID("{BCC18B79-BA16-442F-80C4-8A59C30C463B}");
    private static final int THUMBNAIL_ONLY = 0x8;
    private static final int BIGGER_IS_FINE = 0x1;

    private interface Shell extends Library {
        Shell INSTANCE = Native.load("shell32", Shell.class);

        int SHCreateItemFromParsingName(WString path, com.sun.jna.Pointer bind, Guid.IID iid, PointerByReference out);
    }

    @Structure.FieldOrder({"type", "width", "height", "widthBytes", "planes", "bitsPixel", "bits"})
    public static class Bitmap extends Structure {
        public int type;
        public int width;
        public int height;
        public int widthBytes;
        public short planes;
        public short bitsPixel;
        public com.sun.jna.Pointer bits;
    }

    private interface Gdi extends Library {
        Gdi INSTANCE = Native.load("gdi32", Gdi.class, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS);

        int GetObject(com.sun.jna.Pointer h, int size, Bitmap out);
    }

    /** @param iconToo the icon of the file type when there is no thumbnail; null = nothing to show */
    public static ShellImage of(Path file, int size, boolean iconToo) {
        Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED);
        PointerByReference p = new PointerByReference();
        if (Shell.INSTANCE.SHCreateItemFromParsingName(new WString(file.toAbsolutePath().toString()), null, I_FACTORY, p) < 0) return null;
        try (Com factory = new Com(p.getValue())) {
            long dimensions = (long) size << 32 | size; // SIZE by value
            PointerByReference bitmap = new PointerByReference();
            int hr = factory.call(3, dimensions, THUMBNAIL_ONLY | BIGGER_IS_FINE, bitmap);
            if (hr < 0 && iconToo) hr = factory.call(3, Math.min(size, 256) * 0x1_0000_0001L, 0, bitmap);
            if (hr < 0 || bitmap.getValue() == null) return null;
            WinDef.HBITMAP h = new WinDef.HBITMAP(bitmap.getValue());
            try {
                return pixels(h);
            } finally {
                GDI32.INSTANCE.DeleteObject(h);
            }
        }
    }

    private static ShellImage pixels(WinDef.HBITMAP h) {
        Bitmap b = new Bitmap();
        if (Gdi.INSTANCE.GetObject(h.getPointer(), b.size(), b) == 0) return null;
        int w = b.width;
        int ht = Math.abs(b.height);
        WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
        info.bmiHeader.biWidth = w;
        info.bmiHeader.biHeight = -ht; // from the top down
        info.bmiHeader.biPlanes = 1;
        info.bmiHeader.biBitCount = 32;
        info.bmiHeader.biCompression = WinGDI.BI_RGB;
        Memory m = new Memory(4L * w * ht);
        WinDef.HDC dc = User32.INSTANCE.GetDC(null);
        try {
            if (GDI32.INSTANCE.GetDIBits(dc, h, 0, ht, m, info, WinGDI.DIB_RGB_COLORS) == 0) return null;
        } finally {
            User32.INSTANCE.ReleaseDC(null, dc);
        }
        int[] argb = m.getIntArray(0, w * ht);
        boolean alpha = false;
        for (int x : argb) {
            if (x >>> 24 != 0) {
                alpha = true;
                break;
            }
        }
        if (!alpha) for (int i = 0; i < argb.length; i++) argb[i] |= 0xFF000000;
        return new ShellImage(w, ht, argb);
    }
}
