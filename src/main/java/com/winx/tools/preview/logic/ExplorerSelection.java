package com.winx.tools.preview.logic;

import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.Variant;
import com.sun.jna.platform.win32.WTypes;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.winx.core.AppLog;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Which file is selected in the Explorer window (or on the desktop) in front, asked from Explorer itself
 * through its COM interfaces. Works with the tabs of Windows 11. Nothing is changed or copied.
 */
public final class ExplorerSelection {

    /** @param files everything the folder shows, in the order on screen; contains {@code selected} */
    public record Found(Path selected, List<Path> files) {}

    private static final int MAX_NEIGHBOURS = 1500;

    private static final Guid.CLSID SHELL_WINDOWS = new Guid.CLSID("{9BA05972-F6A8-11CF-A442-00A0C90A8F39}");
    private static final Guid.IID I_SHELL_WINDOWS = new Guid.IID("{85CB6900-4D95-11CF-960C-0080C7F4EE85}");
    private static final Guid.IID I_SERVICE_PROVIDER = new Guid.IID("{6D5140C1-7436-11CE-8034-00AA006009FA}");
    private static final Guid.IID S_TOP_LEVEL_BROWSER = new Guid.IID("{4C96BE40-915C-11CF-99D3-00AA004AE837}");
    private static final Guid.IID I_SHELL_BROWSER = new Guid.IID("{000214E2-0000-0000-C000-000000000046}");
    private static final Guid.IID I_FOLDER_VIEW = new Guid.IID("{CDE725B0-CCC9-4519-917E-325D72FAB4CE}");
    private static final Guid.IID I_SHELL_ITEM_ARRAY = new Guid.IID("{B63EA76D-1F85-456F-A19C-48159EFA858B}");

    private static final int SELECTION = 1;
    private static final int ALL_IN_ORDER = 2 | 0x80000000;
    private static final int SIGDN_FILESYSPATH = 0x80058000;

    /** COM objects belong to the thread that made them, so everything happens on this one. */
    private static final ExecutorService THREAD = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(() -> {
            Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED);
            r.run();
        }, "explorer-selection");
        t.setDaemon(true);
        return t;
    });

    private ExplorerSelection() {}

    /** Is a list of files in front, and not a text field in it (renaming, address bar, search)? Cheap. */
    public static boolean inFront() {
        WinDef.HWND w = User32.INSTANCE.GetForegroundWindow();
        if (w == null || !isExplorer(w)) return false;
        WinUser.GUITHREADINFO g = new WinUser.GUITHREADINFO();
        if (!User32.INSTANCE.GetGUIThreadInfo(User32.INSTANCE.GetWindowThreadProcessId(w, null), g)) return false;
        if (g.hwndCaret != null) return false;
        if (g.hwndFocus == null) return true;
        String focus = className(g.hwndFocus);
        return focus.equals("DirectUIHWND") || focus.equals("SysListView32");
    }

    static boolean isExplorer(WinDef.HWND w) {
        String c = className(w);
        return c.equals("CabinetWClass") || isDesktop(c);
    }

    private static boolean isDesktop(String c) {
        return c.equals("Progman") || c.equals("WorkerW");
    }

    private static String className(WinDef.HWND w) {
        char[] b = new char[128];
        return new String(b, 0, User32.INSTANCE.GetClassName(w, b, b.length));
    }

    /** The selection in the window in front; completes with null when there is none. */
    public static Future<Found> read() {
        WinDef.HWND w = User32.INSTANCE.GetForegroundWindow();
        return THREAD.submit(() -> {
            try {
                return w == null ? null : read(w, isDesktop(className(w)));
            } catch (RuntimeException | Error e) {
                AppLog.error("Cannot read the selection in Explorer", e);
                return null;
            }
        });
    }

    static Found readDesktop() throws Exception {
        return THREAD.submit(() -> read(null, true)).get();
    }

    private static Found read(WinDef.HWND window, boolean desktop) {
        try (Com windows = create(SHELL_WINDOWS, I_SHELL_WINDOWS)) {
            if (windows == null) return null;
            if (desktop) {
                try (Com d = desktopWindow(windows)) {
                    return d == null ? null : fromBrowser(d, null);
                }
            }
            // the tab in front is the first of these children
            WinDef.HWND tab = User32.INSTANCE.FindWindowEx(window, null, "ShellTabWindowClass", null);
            IntByReference n = new IntByReference();
            windows.call(7, n); // get_Count
            for (int i = 0; i < n.getValue(); i++) {
                PointerByReference p = new PointerByReference();
                Variant.VARIANT.ByValue index = new Variant.VARIANT.ByValue();
                index.setValue(Variant.VT_I4, new WinDef.LONG(i));
                if (windows.call(8, index, p) != 0 || p.getValue() == null) continue; // Item
                try (Com item = new Com(p.getValue())) {
                    Found f = fromBrowser(item, tab == null ? window : tab);
                    if (f != null) return f;
                }
            }
            return null;
        }
    }

    private static Com desktopWindow(Com windows) {
        Variant.VARIANT.ByReference location = new Variant.VARIANT.ByReference();
        location.setValue(Variant.VT_I4, new WinDef.LONG(0)); // CSIDL_DESKTOP
        Variant.VARIANT.ByReference root = new Variant.VARIANT.ByReference();
        IntByReference hwnd = new IntByReference();
        PointerByReference p = new PointerByReference();
        int hr = windows.call(15, location, root, 8, hwnd, 1, p); // FindWindowSW(SWC_DESKTOP, SWFO_NEEDDISPATCH)
        return hr == 0 && p.getValue() != null ? new Com(p.getValue()) : null;
    }

    /** @param wanted the window this browser has to be in; null = any */
    private static Found fromBrowser(Com item, WinDef.HWND wanted) {
        try (Com services = item.query(I_SERVICE_PROVIDER)) {
            if (services == null) return null;
            PointerByReference p = new PointerByReference();
            if (services.call(3, S_TOP_LEVEL_BROWSER, I_SHELL_BROWSER, p) != 0) return null; // QueryService
            try (Com browser = new Com(p.getValue())) {
                if (wanted != null) {
                    PointerByReference h = new PointerByReference();
                    browser.call(3, h); // GetWindow
                    if (!java.util.Objects.equals(h.getValue(), wanted.getPointer())
                            && !java.util.Objects.equals(h.getValue(), User32.INSTANCE.GetAncestor(wanted, 2).getPointer())) return null;
                }
                PointerByReference v = new PointerByReference();
                if (browser.call(15, v) != 0 || v.getValue() == null) return null; // QueryActiveShellView
                try (Com shellView = new Com(v.getValue()); Com view = shellView.query(I_FOLDER_VIEW)) {
                    if (view == null) return null;
                    List<Path> selected = items(view, SELECTION, 1);
                    if (selected.isEmpty()) return null;
                    List<Path> all = items(view, ALL_IN_ORDER, MAX_NEIGHBOURS);
                    return new Found(selected.get(0), all.contains(selected.get(0)) ? all : List.of(selected.get(0)));
                }
            }
        }
    }

    private static List<Path> items(Com view, int which, int max) {
        List<Path> out = new ArrayList<>();
        PointerByReference p = new PointerByReference();
        if (view.call(8, which, I_SHELL_ITEM_ARRAY, p) != 0 || p.getValue() == null) return out; // Items
        try (Com array = new Com(p.getValue())) {
            IntByReference n = new IntByReference();
            array.call(7, n); // GetCount
            for (int i = 0; i < Math.min(max, n.getValue()); i++) {
                PointerByReference one = new PointerByReference();
                if (array.call(8, i, one) != 0) continue; // GetItemAt
                try (Com item = new Com(one.getValue())) {
                    PointerByReference name = new PointerByReference();
                    if (item.call(5, SIGDN_FILESYSPATH, name) != 0) continue; // GetDisplayName: not a real file
                    out.add(Path.of(name.getValue().getWideString(0)));
                    Ole32.INSTANCE.CoTaskMemFree(name.getValue());
                } catch (java.nio.file.InvalidPathException e) {
                    // a name Java cannot hold
                }
            }
        }
        return out;
    }

    private static Com create(Guid.CLSID clsid, Guid.IID iid) {
        PointerByReference p = new PointerByReference();
        WinNT.HRESULT hr = Ole32.INSTANCE.CoCreateInstance(clsid, null, WTypes.CLSCTX_LOCAL_SERVER | WTypes.CLSCTX_INPROC_SERVER, iid, p);
        return hr.intValue() == 0 ? new Com(p.getValue()) : null;
    }

    /** For the harness: every open Explorer window. */
    static List<Found> readAll(List<WinDef.HWND> windows) throws Exception {
        List<Found> out = new ArrayList<>();
        for (WinDef.HWND w : windows) out.add(THREAD.submit(() -> read(w, false)).get());
        return out;
    }
}
