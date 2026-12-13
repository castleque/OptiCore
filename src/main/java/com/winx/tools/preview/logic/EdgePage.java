package com.winx.tools.preview.logic;

import com.sun.jna.CallbackReference;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.winx.core.AppLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * A web page drawn by the engine of Microsoft Edge (WebView2), which is a part of Windows 11: the same
 * abilities as in a browser, WebGL included. It lives in a child window inside ours. Nothing is remembered
 * between pages, and a page gets no camera, no downloads and no way to start programs.
 * One thread with a message loop only: the JavaFX one.
 */
public final class EdgePage implements AutoCloseable {

    /** What the page asks of the window around it. Called on the same thread. */
    public interface Owner {
        /** @return may the page itself move to this address? */
        boolean mayGo(String address, boolean byUser);

        void ready(EdgePage page);

        void failed(String why);

        void escape();

        void focus(boolean inside);
    }

    private static final String CLIENT = "Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    private static final int VK_ESCAPE = 0x1B;
    private static final int DENY = 2;

    /**
     * The engine takes colours of fields and buttons from Windows. Where the user has made them light on dark,
     * a light page gets pale text on white. This gives the usual colours; any style of the page is stronger.
     */
    private static final String FIELDS = """
            (() => { const s = document.createElement('style');
            s.textContent = '@layer opticore-fields { input, textarea, select { color: light-dark(#000, #fff); background-color: light-dark(#fff, #3b3b3b) }'
              + ' button, input:is([type=button], [type=submit], [type=reset]) { color: light-dark(#000, #fff); background-color: light-dark(#efefef, #6b6b6b) } }';
            (document.head || document.documentElement).prepend(s); })()""";

    // positions of the methods in the interfaces of WebView2
    private static final int ENV_OPTIONS = 20, ENV_CONTROLLER = 21, OPTIONS_PRIVATE = 6;
    private static final int C_VISIBLE = 4, C_BOUNDS = 6, C_GOT_FOCUS = 15, C_LOST_FOCUS = 17, C_KEY = 19, C_MOVED = 23, C_CLOSE = 24, C_WEB = 25;
    private static final int W_SETTINGS = 3, W_GO = 5, W_STARTING = 7, W_COMPLETED = 15, W_FRAME_STARTING = 17, W_PERMISSION = 23, W_FAILED = 25,
            W_SCRIPT = 29, W_NEW_WINDOW = 44, W_DOCUMENT = 64, W_DOWNLOAD = 75, W_OTHER_PROGRAM = 117;
    private static final int S_SCRIPTS = 4, S_MESSAGES = 6, S_STATUS = 10, S_TOOLS = 12, S_MENU = 14, S_OBJECTS = 16, S_KEYS = 24;

    private final Owner owner;
    private Com environment;
    private Com controller;
    private Com web;
    private Com settings;
    private boolean closed;

    private EdgePage(Owner owner) {
        this.owner = owner;
    }

    /** @return where Windows keeps the engine, null when there is none */
    public static Path engine() {
        for (String key : new String[]{"SOFTWARE\\WOW6432Node\\" + CLIENT, "SOFTWARE\\" + CLIENT}) {
            for (WinReg.HKEY root : new WinReg.HKEY[]{WinReg.HKEY_LOCAL_MACHINE, WinReg.HKEY_CURRENT_USER}) {
                try {
                    if (!Advapi32Util.registryKeyExists(root, key)) continue;
                    Path p = Path.of(Advapi32Util.registryGetStringValue(root, key, "location"),
                            Advapi32Util.registryGetStringValue(root, key, "pv"), "EBWebView", "x64", "EmbeddedBrowserWebView.dll");
                    if (Files.isRegularFile(p)) return p;
                } catch (RuntimeException e) {
                    // no such value: look further
                }
            }
        }
        return null;
    }

    /** The answer comes later, to the owner. @param memory folder for the engine's own files */
    public static EdgePage open(WinDef.HWND parent, Path memory, Owner owner) {
        EdgePage p = new EdgePage(owner);
        try {
            Path engine = engine();
            if (engine == null) throw new IllegalStateException("no WebView2");
            Files.createDirectories(memory);
            Function create = NativeLibrary.getInstance(engine.toString()).getFunction("CreateWebViewEnvironmentWithOptionsInternal");
            Pointer options = Ours.options();
            Ours.lend(Ours.ENVIRONMENT_MADE, (hr, env) -> p.guard(() -> p.environment(hr, env, parent)), h ->
                    create.invokeInt(new Object[]{1, 0, new WString(memory.toAbsolutePath().toString()), options, h}));
            Ours.count(options, -1);
        } catch (IOException | RuntimeException | Error e) {
            p.fail(e);
        }
        return p;
    }

    /** The engine has started. Asks it for a page in private mode, so that nothing is left on the disk. */
    private void environment(Pointer hr, Pointer env, WinDef.HWND parent) {
        Com.check((int) Pointer.nativeValue(hr));
        if (closed) return;
        environment = need(new Com(env).query(new Guid.IID("{ee0eb9df-6f12-46ce-b53f-3f47b9c928e0}")), "old WebView2");
        PointerByReference o = new PointerByReference();
        environment.must(ENV_OPTIONS, o);
        try (Com options = new Com(o.getValue())) {
            options.must(OPTIONS_PRIVATE, 1);
            Ours.lend(Ours.CONTROLLER_MADE, (r, c) -> guard(() -> controller(r, c)), h -> environment.call(ENV_CONTROLLER, parent, options.self, h));
        }
    }

    private void controller(Pointer hr, Pointer c) {
        Com.check((int) Pointer.nativeValue(hr));
        controller = new Com(c);
        controller.call(1); // ours from now on
        if (closed) {
            release();
            return;
        }
        PointerByReference p = new PointerByReference();
        controller.must(C_WEB, p);
        web = new Com(p.getValue());
        web.must(W_SETTINGS, p);
        settings = new Com(p.getValue());
        for (int off : new int[]{S_SCRIPTS, S_MESSAGES, S_STATUS, S_TOOLS, S_MENU, S_OBJECTS}) settings.must(off, 0);
        able(settings, "{fdb5ab74-af33-4854-84f0-0a631deb5eba}").must(S_KEYS, 0); // printing, search and the like

        on(web, W_STARTING, args -> {
            if (!owner.mayGo(text(args, 3), flag(args, 4))) args.must(8, 1);
        });
        on(web, W_FRAME_STARTING, args -> {
            if (!text(args, 3).matches("(?i)(https?|about|data|blob):.*")) args.must(8, 1);
        });
        on(web, W_COMPLETED, args -> {
            // "stopped" is what our own refusals look like
            IntByReference why = new IntByReference();
            args.must(4, why);
            if (!flag(args, 3)) AppLog.info("Page: not loaded, reason " + why.getValue());
        });
        on(web, W_PERMISSION, args -> args.must(7, DENY));
        on(web, W_NEW_WINDOW, args -> {
            args.must(6, 1);
            owner.mayGo(text(args, 3), flag(args, 8));
        });
        if (darkFields()) on(able(web, "{9E8F0CF8-E670-4B5E-B2BC-73E061E3184C}"), W_DOCUMENT, args -> ask(FIELDS, r -> { }));
        on(able(web, "{20d02d59-6df2-42dc-bd06-f98a694b1302}"), W_DOWNLOAD, args -> args.must(5, 1));
        on(able(web, "{7a626017-28be-49b2-b865-3ba2b3522d90}"), W_OTHER_PROGRAM, args -> args.must(7, 1));
        on(web, W_FAILED, args -> {
            IntByReference kind = new IntByReference();
            args.must(3, kind);
            if (kind.getValue() <= 1) owner.failed("the page crashed"); // the rest starts again by itself
        });
        on(controller, C_GOT_FOCUS, args -> owner.focus(true));
        on(controller, C_LOST_FOCUS, args -> owner.focus(false));
        on(controller, C_KEY, args -> {
            IntByReference kind = new IntByReference();
            IntByReference key = new IntByReference();
            args.must(3, kind);
            args.must(4, key);
            if (kind.getValue() == 0 && key.getValue() == VK_ESCAPE) {
                args.must(8, 1);
                owner.escape();
            }
        });
        owner.ready(this);
    }

    public void go(String address) {
        if (web != null) web.must(W_GO, new WString(address));
    }

    /** Works from the next page on. */
    public void scripts(boolean on) {
        if (settings != null) settings.must(S_SCRIPTS, on ? 1 : 0);
    }

    /** In pixels of the window around. */
    public void place(int x, int y, int width, int height) {
        if (controller == null) return;
        Memory r = new Memory(16);
        r.write(0, new int[]{x, y, x + width, y + height}, 0, 4);
        controller.call(C_BOUNDS, r); // a structure of this size goes by its address
    }

    public void visible(boolean on) {
        if (controller != null) controller.call(C_VISIBLE, on ? 1 : 0);
    }

    /** The window around was moved: lists that drop down have to know it. */
    public void moved() {
        if (controller != null) controller.call(C_MOVED);
    }

    /** Asks the page from our side; works with its own scripts off. @param answer gets JSON */
    void ask(String script, Consumer<String> answer) {
        Ours.lend(Ours.UNKNOWN, (hr, json) -> answer.accept(json == null ? null : json.getWideString(0)), h -> web.call(W_SCRIPT, new WString(script), h));
    }

    @Override
    public void close() {
        closed = true;
        release();
    }

    private void release() {
        Com c = controller;
        controller = null;
        if (c != null) c.call(C_CLOSE);
        for (Com x : new Com[]{settings, web, c, environment}) if (x != null) x.close();
        settings = web = environment = null;
    }

    // ---------- small helpers ----------

    private static Com need(Com c, String why) {
        if (c == null) throw new IllegalStateException(why);
        return c;
    }

    /** The same object in a newer interface. The object lives as long as its first face, so this one is let go at once. */
    private static Com able(Com c, String iid) {
        Com newer = need(c.query(new Guid.IID(iid)), "old WebView2 " + iid);
        newer.close();
        return newer;
    }

    /** Subscribes to an event of the engine. An error in our code must not reach the engine. */
    private void on(Com source, int method, Consumer<Com> what) {
        Memory token = new Memory(8);
        Ours.lend(Ours.UNKNOWN, (sender, args) -> {
            if (closed) return;
            try {
                what.accept(args == null ? null : new Com(args));
            } catch (RuntimeException | Error e) {
                AppLog.error("Page event " + method, e);
            }
        }, h -> source.call(method, h, token));
    }

    private void guard(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException | Error e) {
            fail(e);
        }
    }

    private void fail(Throwable e) {
        boolean tell = !closed;
        close();
        if (tell) owner.failed(String.valueOf(e.getMessage()));
    }

    private static boolean darkFields() {
        Function colour = NativeLibrary.getInstance("user32").getFunction("GetSysColor");
        return light(colour.invokeInt(new Object[]{8})) > light(colour.invokeInt(new Object[]{5})); // text and window
    }

    private static int light(int rgb) {
        return (rgb & 255) + (rgb >> 8 & 255) + (rgb >> 16 & 255);
    }

    private static boolean flag(Com args, int method) {
        IntByReference b = new IntByReference();
        args.must(method, b);
        return b.getValue() != 0;
    }

    /** Reads a text property. The engine gives the memory away, so it is freed here. */
    private static String text(Com args, int method) {
        PointerByReference p = new PointerByReference();
        args.must(method, p);
        if (p.getValue() == null) return "";
        try {
            return p.getValue().getWideString(0);
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(p.getValue());
        }
    }

    /**
     * Objects of ours that the engine calls. The code it jumps to is made once and is never freed, so a late
     * call after the window is closed does no harm.
     */
    private static final class Ours {

        interface Ask extends StdCallLibrary.StdCallCallback {
            int call(Pointer self, Pointer iid, Pointer out);
        }

        interface Count extends StdCallLibrary.StdCallCallback {
            int call(Pointer self);
        }

        interface Invoke extends StdCallLibrary.StdCallCallback {
            int call(Pointer self, Pointer a, Pointer b);
        }

        interface Value extends StdCallLibrary.StdCallCallback {
            int call(Pointer self, Pointer out);
        }

        private static final class Thing {
            final Memory memory = new Memory(Native.POINTER_SIZE);
            final BiConsumer<Pointer, Pointer> what;
            final String iid;
            int refs = 1; // ours, until the engine has taken it

            Thing(BiConsumer<Pointer, Pointer> what, String iid) {
                this.what = what;
                this.iid = iid;
            }
        }

        private static final int E_NOINTERFACE = 0x80004002;
        static final String ENVIRONMENT_MADE = "{4E8A3389-C9D8-4BD2-B6B5-124FEE6CC14D}";
        static final String CONTROLLER_MADE = "{6C4819F3-C9B7-4260-8127-C9F5BDE7F68C}";
        static final String UNKNOWN = "{00000000-0000-0000-C000-000000000046}";
        private static final String OPTIONS = "{2FDE08A8-1E9A-4766-8C05-95A9CEB9D1C5}";
        private static final Map<Long, Thing> LIVE = new ConcurrentHashMap<>();

        private static final Ask ASK = (self, iid, out) -> {
            String asked = new Guid.GUID(iid).toGuidString();
            Thing t = LIVE.get(Pointer.nativeValue(self));
            boolean known = t != null && (asked.equalsIgnoreCase(UNKNOWN) || asked.equalsIgnoreCase(t.iid));
            out.setPointer(0, known ? self : null);
            if (!known) return E_NOINTERFACE;
            count(self, 1);
            return 0;
        };
        private static final Count ADD = self -> count(self, 1);
        private static final Count RELEASE = self -> count(self, -1);
        private static final Invoke INVOKE = (self, a, b) -> {
            Thing t = LIVE.get(Pointer.nativeValue(self));
            if (t != null) t.what.accept(a, b);
            return 0;
        };
        private static final Value EMPTY = (self, out) -> string(out, "");
        private static final Value VERSION = (self, out) -> string(out, "110.0.1587.40"); // the first with all we call
        private static final Value NO = (self, out) -> {
            out.setInt(0, 0);
            return 0;
        };
        private static final Value SET = (self, out) -> 0;

        private static final Memory HANDLER = table(ASK, ADD, RELEASE, INVOKE);
        private static final Memory OPTION = table(ASK, ADD, RELEASE, EMPTY, SET, EMPTY, SET, VERSION, SET, NO, SET);

        private static Memory table(com.sun.jna.Callback... methods) {
            Memory m = new Memory((long) methods.length * Native.POINTER_SIZE);
            for (int i = 0; i < methods.length; i++) m.setPointer((long) i * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(methods[i]));
            return m;
        }

        /** Gives the engine something to call later. */
        static void lend(String iid, BiConsumer<Pointer, Pointer> what, ToIntFunction<Pointer> to) {
            Pointer p = thing(new Thing(what, iid), HANDLER);
            try {
                Com.check(to.applyAsInt(p));
            } finally {
                count(p, -1);
            }
        }

        static Pointer options() {
            return thing(new Thing(null, OPTIONS), OPTION);
        }

        private static Pointer thing(Thing t, Memory table) {
            t.memory.setPointer(0, table);
            LIVE.put(Pointer.nativeValue(t.memory), t);
            return t.memory;
        }

        static int count(Pointer self, int by) {
            Thing t = LIVE.get(Pointer.nativeValue(self));
            if (t == null) return 0;
            synchronized (t) {
                t.refs += by;
                if (t.refs <= 0 && by < 0) LIVE.remove(Pointer.nativeValue(self));
                return t.refs;
            }
        }

        private static int string(Pointer out, String s) {
            Pointer p = Ole32.INSTANCE.CoTaskMemAlloc((s.length() + 1) * 2L);
            p.setWideString(0, s);
            out.setPointer(0, p);
            return 0;
        }
    }
}
