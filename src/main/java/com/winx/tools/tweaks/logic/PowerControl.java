package com.winx.tools.tweaks.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Changes power settings and remembers in {@link UndoStore} how they were, so all of it can be put back. */
public final class PowerControl {

    /** The real Windows calls; tests use a fake. */
    public interface Api {
        List<Power.Scheme> schemes();
        boolean activate(String guid);
        String addUltimate();
        boolean delete(String guid);
        Power.Mode mode();
        boolean setMode(Power.Mode m);
        boolean[] usb(String scheme);
        boolean setUsb(String scheme, boolean pluggedIn, boolean battery) throws InterruptedException;
        boolean hibernation();
        /** 0 = done, {@link TweakEngine#DECLINED} = no administrator rights, other = failed. */
        int setHibernation(boolean on) throws InterruptedException;
    }

    static final String SCHEME = "power.scheme";
    static final String MODE = "power.mode";
    static final String HIBERNATION = "power.hibernation";
    static final String USB = "power.usb:";
    static final String ADDED = "power.added:";

    private final Api api;
    private final UndoStore undo;

    public PowerControl(Api api, UndoStore undo) {
        this.api = api;
        this.undo = undo;
    }

    public boolean canRestore() {
        return !undo.all("power.").isEmpty();
    }

    private String active() {
        return api.schemes().stream().filter(Power.Scheme::active).map(Power.Scheme::guid).findFirst().orElse(null);
    }

    public boolean activate(String guid) {
        String was = active();
        if (was == null) return false;
        undo.before(SCHEME, was);
        api.activate(guid);
        String now = active();
        undo.after(SCHEME, now);
        return guid.equals(now);
    }

    public boolean addUltimate() {
        String g = api.addUltimate();
        if (g == null) return false;
        undo.before(ADDED + g, "added");
        return true;
    }

    public boolean setMode(Power.Mode m) {
        Power.Mode was = api.mode();
        if (was == null) return false;
        undo.before(MODE, was.name());
        api.setMode(m);
        Power.Mode now = api.mode();
        if (now != null) undo.after(MODE, now.name());
        return now == m;
    }

    /** For the active plan, plugged in and on battery alike. */
    public boolean setUsb(boolean allowed) throws InterruptedException {
        String scheme = active();
        return scheme != null && setUsb(scheme, allowed, allowed);
    }

    private boolean setUsb(String scheme, boolean pluggedIn, boolean battery) throws InterruptedException {
        boolean[] was = api.usb(scheme);
        if (was == null) return false;
        undo.before(USB + scheme, text(was));
        api.setUsb(scheme, pluggedIn, battery);
        boolean[] now = api.usb(scheme);
        if (now == null) return false;
        undo.after(USB + scheme, text(now));
        return now[0] == pluggedIn && now[1] == battery;
    }

    /** 0 = done, {@link TweakEngine#DECLINED}, other = failed. */
    public int setHibernation(boolean on) throws InterruptedException {
        undo.before(HIBERNATION, String.valueOf(api.hibernation()));
        int code = api.setHibernation(on);
        boolean now = api.hibernation();
        undo.after(HIBERNATION, String.valueOf(now));
        return now == on ? 0 : code == 0 ? 1 : code;
    }

    /** Puts everything back; what could not be restored, in words (empty = all done). */
    public List<String> restore() throws InterruptedException {
        List<String> failed = new ArrayList<>();
        String scheme = undo.original(SCHEME);
        if (scheme != null && !activate(scheme)) failed.add("схема питания");
        for (Map.Entry<String, String> e : undo.all(USB).entrySet()) {
            boolean exists = api.schemes().stream().anyMatch(s -> s.guid().equals(e.getKey()));
            if (!exists) undo.forget(USB + e.getKey()); // the plan is gone, and its settings with it
            else if (!setUsb(e.getKey(), e.getValue().charAt(0) == '1', e.getValue().charAt(1) == '1')) failed.add("USB");
        }
        for (String added : undo.all(ADDED).keySet()) {
            boolean exists = api.schemes().stream().anyMatch(s -> s.guid().equals(added));
            if (!exists || api.delete(added)) undo.forget(ADDED + added);
            else failed.add("добавленная схема");
        }
        String mode = undo.original(MODE);
        if (mode != null && !setMode(Power.Mode.valueOf(mode))) failed.add("режим питания");
        String hiber = undo.original(HIBERNATION);
        if (hiber != null && setHibernation(Boolean.parseBoolean(hiber)) != 0) failed.add("гибернация");
        return failed;
    }

    private static String text(boolean[] v) {
        return (v[0] ? "1" : "0") + (v[1] ? "1" : "0");
    }

    /** The real thing. */
    public static Api windows(Registry reg, TweakEngine.AdminRunner admin) {
        return new Api() {
            @Override public List<Power.Scheme> schemes() { return Power.schemes(); }
            @Override public boolean activate(String guid) { return Power.activate(guid); }
            @Override public String addUltimate() { return Power.addUltimate(); }
            @Override public boolean delete(String guid) { return Power.delete(guid); }
            @Override public Power.Mode mode() { return Power.mode(); }
            @Override public boolean setMode(Power.Mode m) { return Power.setMode(m); }
            @Override public boolean[] usb(String scheme) { return Power.usbSuspend(scheme); }
            @Override public boolean setUsb(String s, boolean ac, boolean dc) throws InterruptedException {
                return Power.setUsbSuspend(s, ac, dc) || admin.run(Power.usbSuspendCommands(s, ac, dc)) == 0;
            }
            @Override public boolean hibernation() { return Power.hibernation(reg); }
            @Override public int setHibernation(boolean on) throws InterruptedException {
                return admin.run(List.of(Power.hibernateCommand(on)));
            }
        };
    }
}
