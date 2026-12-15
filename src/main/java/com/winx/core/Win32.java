package com.winx.core;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.W32APIOptions;

/** Small Windows API bindings not covered by jna-platform. */
public final class Win32 {

    private Win32() {}

    public interface Shell32Ext extends Library {
        Shell32Ext INSTANCE = Native.load("shell32", Shell32Ext.class, W32APIOptions.DEFAULT_OPTIONS);

        /** Non-zero when the process runs elevated. */
        int IsUserAnAdmin();
    }

    /** SHQUERYRBINFO: size and item count of the Recycle Bin. */
    @com.sun.jna.Structure.FieldOrder({"cbSize", "i64Size", "i64NumItems"})
    public static class RecycleBinInfo extends com.sun.jna.Structure {
        public int cbSize;
        public long i64Size;
        public long i64NumItems;

        public RecycleBinInfo() {
            cbSize = size();
        }
    }

    public interface Shell32Bin extends Library {
        Shell32Bin INSTANCE = Native.load("shell32", Shell32Bin.class, W32APIOptions.DEFAULT_OPTIONS);

        int SHERB_NOCONFIRMATION = 0x1;
        int SHERB_NOPROGRESSUI = 0x2;
        int SHERB_NOSOUND = 0x4;

        /** @param rootPath null = all drives. Returns S_OK (0) on success. */
        int SHQueryRecycleBin(String rootPath, RecycleBinInfo info);

        int SHEmptyRecycleBin(WinDef.HWND hwnd, String rootPath, int flags);
    }

    public interface Kernel32Ext extends Library {
        Kernel32Ext INSTANCE = Native.load("kernel32", Kernel32Ext.class);

        /** OEM code page used by console programs, e.g. 866 on Russian Windows. */
        int GetOEMCP();

        /** With -1 and -1 the pages go back to Windows; they return as soon as they are used again. */
        boolean SetProcessWorkingSetSize(com.sun.jna.platform.win32.WinNT.HANDLE process, long min, long max);
    }

    /** Charset that console tools such as schtasks.exe print in. */
    public static java.nio.charset.Charset consoleCharset() {
        try {
            return java.nio.charset.Charset.forName("CP" + Kernel32Ext.INSTANCE.GetOEMCP());
        } catch (Throwable t) {
            return java.nio.charset.Charset.defaultCharset();
        }
    }

    public interface Dwmapi extends Library {
        Dwmapi INSTANCE = Native.load("dwmapi", Dwmapi.class);

        int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
        int DWMWA_BORDER_COLOR = 34;
        int DWMWA_CAPTION_COLOR = 35;
        int DWMWA_TEXT_COLOR = 36;

        int DwmSetWindowAttribute(WinDef.HWND hwnd, int attribute, IntByReference value, int size);
    }

    /** Converts {@code 0xRRGGBB} to a Windows COLORREF ({@code 0x00BBGGRR}). */
    public static int colorRef(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return (b << 16) | (g << 8) | r;
    }
}
