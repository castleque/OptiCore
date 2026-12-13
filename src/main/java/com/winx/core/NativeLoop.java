package com.winx.core;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.W32APIOptions;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * An invisible window of OptiCore that hears about keys and the clipboard while other programs are in
 * front. Windows sends it a copy of key presses, so nothing is delayed or swallowed, and only the one
 * watched key is looked at: what is typed is neither kept nor passed on. All callbacks run on its thread.
 */
public final class NativeLoop implements AutoCloseable {

    private static final int WM_APP_RUN = 0x8001;
    private static final int WM_INPUT = 0x00FF;
    private static final int WM_HOTKEY = 0x0312;
    private static final int WM_CLIPBOARDUPDATE = 0x031D;
    private static final int RIDEV_INPUTSINK = 0x100;
    private static final int RIDEV_REMOVE = 0x1;
    private static final int RID_INPUT = 0x10000003;
    private static final int HEADER = Native.POINTER_SIZE == 8 ? 24 : 16;
    private static final int MOD_NOREPEAT = 0x4000;
    /** Space right after another key is typing the name of a file, not a wish to look at it. */
    private static final long TYPING_MS = 900;

    private interface User32X extends Library {
        User32X INSTANCE = Native.load("user32", User32X.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean AddClipboardFormatListener(WinDef.HWND w);

        boolean RemoveClipboardFormatListener(WinDef.HWND w);

        boolean RegisterRawInputDevices(RawDevice d, int count, int size);

        int GetRawInputData(Pointer input, int command, Pointer data, IntByReference size, int headerSize);
    }

    @Structure.FieldOrder({"usagePage", "usage", "flags", "target"})
    public static class RawDevice extends Structure {
        public short usagePage = 1;
        public short usage = 6; // keyboard
        public int flags;
        public WinDef.HWND target;
    }

    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final CompletableFuture<WinDef.HWND> window = new CompletableFuture<>();
    private final Map<Integer, Runnable> hotkeys = new HashMap<>();
    private final WinUser.WindowProc proc = this::message; // kept here: Windows calls it
    private Hotkey watched;
    private Runnable onWatched;
    private final Map<String, Runnable> onClipboard = new HashMap<>();
    private boolean held;
    private long lastOther;

    private static NativeLoop shared;

    /** The one all tools use; started when the first of them needs it. */
    public static synchronized NativeLoop shared() {
        if (shared == null) shared = new NativeLoop();
        return shared;
    }

    public static synchronized boolean started() {
        return shared != null;
    }

    public NativeLoop() {
        Thread t = new Thread(this::loop, "native-loop");
        t.setDaemon(true);
        t.start();
    }

    /** Life of the thread: makes a message-only window, then hands out Windows messages until it is closed. */
    private void loop() {
        WinDef.HWND w = null;
        try {
            WinUser.WNDCLASSEX c = new WinUser.WNDCLASSEX();
            c.lpszClassName = "OptiCoreLoop" + ProcessHandle.current().pid() + "x" + System.identityHashCode(this);
            c.lpfnWndProc = proc;
            c.hInstance = Kernel32.INSTANCE.GetModuleHandle(null);
            User32.INSTANCE.RegisterClassEx(c);
            WinDef.HWND messageOnly = new WinDef.HWND(Pointer.createConstant(-3L));
            w = User32.INSTANCE.CreateWindowEx(0, c.lpszClassName, "", 0, 0, 0, 0, 0, messageOnly, null, c.hInstance, null);
            if (w == null) throw new IllegalStateException("no window: " + Native.getLastError());
            window.complete(w);
            WinUser.MSG m = new WinUser.MSG();
            while (User32.INSTANCE.GetMessage(m, null, 0, 0) > 0) {
                User32.INSTANCE.TranslateMessage(m);
                User32.INSTANCE.DispatchMessage(m);
            }
        } catch (RuntimeException | Error e) {
            AppLog.error("Background keys and clipboard do not work", e);
            window.completeExceptionally(e);
        }
    }

    /** Windows calls this for every message. An error must not leave the method: it would end up in native code. */
    private WinDef.LRESULT message(WinDef.HWND w, int msg, WinDef.WPARAM wp, WinDef.LPARAM lp) {
        try {
            switch (msg) {
                case WM_APP_RUN -> {
                    for (Runnable r; (r = queue.poll()) != null; ) r.run();
                }
                case WM_INPUT -> key(new Pointer(lp.longValue()));
                case WM_HOTKEY -> {
                    Runnable r = hotkeys.get(wp.intValue());
                    if (r != null) r.run();
                }
                case WM_CLIPBOARDUPDATE -> onClipboard.values().forEach(Runnable::run);
                default -> { }
            }
        } catch (RuntimeException | Error e) {
            AppLog.error("Background event failed", e);
        }
        return User32.INSTANCE.DefWindowProc(w, msg, wp, lp);
    }

    private void key(Pointer input) {
        IntByReference size = new IntByReference();
        User32X.INSTANCE.GetRawInputData(input, RID_INPUT, null, size, HEADER);
        if (size.getValue() < HEADER + 16) return;
        Memory m = new Memory(size.getValue());
        User32X.INSTANCE.GetRawInputData(input, RID_INPUT, m, size, HEADER);
        boolean down = (m.getShort(HEADER + 2) & 1) == 0;
        key(m.getShort(HEADER + 6) & 0xFFFF, down, modifiers(), System.currentTimeMillis());
    }

    /**
     * Decides whether the watched key was pressed on its own. Holding it down counts once, and modifiers
     * are not keys.
     */
    void key(int vk, boolean down, int mods, long now) {
        if (watched == null || vk >= 0x10 && vk <= 0x12 || vk >= 0xA0 && vk <= 0xA5 || vk == 0x5B || vk == 0x5C) return;
        if (vk != watched.vk()) {
            if (down && mods == 0 && (vk >= 0x30 && vk <= 0x5A || vk >= 0x60 && vk <= 0x6F || vk >= 0xBA && vk <= 0xE2)) lastOther = now;
            return;
        }
        if (!down) {
            held = false;
            return;
        }
        boolean first = !held;
        held = true;
        if (first && mods == watched.mods() && (!watched.typed() || now - lastOther > TYPING_MS)) onWatched.run();
    }

    private static int modifiers() {
        return (pressed(0x12) ? Hotkey.ALT : 0) | (pressed(0x11) ? Hotkey.CTRL : 0) | (pressed(0x10) ? Hotkey.SHIFT : 0)
                | (pressed(0x5B) || pressed(0x5C) ? Hotkey.WIN : 0);
    }

    private static boolean pressed(int vk) {
        return (User32.INSTANCE.GetAsyncKeyState(vk) & 0x8000) != 0;
    }

    private void run(Runnable r) {
        window.thenAccept(w -> {
            queue.add(r);
            User32.INSTANCE.PostMessage(w, WM_APP_RUN, null, null);
        });
    }

    private WinDef.HWND hwnd() {
        return window.join();
    }

    /** Tells about this key without taking it from the program in front; null = stop. */
    public void watch(Hotkey key, Runnable action) {
        run(() -> {
            RawDevice d = new RawDevice();
            d.flags = key == null ? RIDEV_REMOVE : RIDEV_INPUTSINK;
            d.target = key == null ? null : hwnd();
            if (key != null || watched != null) {
                if (!User32X.INSTANCE.RegisterRawInputDevices(d, 1, d.size())) AppLog.warn("Key is not watched: " + Native.getLastError());
            }
            watched = key;
            onWatched = action;
        });
    }

    /** A combination for the whole system, taken from other programs; null = free it. The result is false when it is taken. */
    public CompletableFuture<Boolean> hotkey(int id, Hotkey key, Runnable action) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        run(() -> {
            if (hotkeys.remove(id) != null) User32.INSTANCE.UnregisterHotKey(hwnd().getPointer(), id);
            boolean ok = key == null || User32.INSTANCE.RegisterHotKey(hwnd(), id, key.mods() | MOD_NOREPEAT, key.vk());
            if (ok && key != null) hotkeys.put(id, action);
            done.complete(ok);
        });
        return done;
    }

    /** Called after every change of the clipboard; null = stop. Each tool has its own place. */
    public void clipboard(String tool, Runnable action) {
        run(() -> {
            boolean was = !onClipboard.isEmpty();
            if (action == null) onClipboard.remove(tool);
            else onClipboard.put(tool, action);
            boolean now = !onClipboard.isEmpty();
            if (now && !was) User32X.INSTANCE.AddClipboardFormatListener(hwnd());
            if (was && !now) User32X.INSTANCE.RemoveClipboardFormatListener(hwnd());
        });
    }

    @Override
    public void close() {
        run(() -> User32.INSTANCE.PostQuitMessage(0));
    }
}
