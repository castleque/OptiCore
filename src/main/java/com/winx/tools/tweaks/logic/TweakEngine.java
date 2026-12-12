package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and changes tweaks. Current-user values are written directly; machine-wide (HKLM) values,
 * when OptiCore runs without administrator rights, go into one script that Windows runs after a
 * single UAC prompt. Before a tweak is changed, the values it touches are saved in
 * {@link TweakBackup}; turning it off again puts exactly those back. The saved values are only
 * forgotten once all of them are really back.
 */
public final class TweakEngine {

    /** Runs command lines with administrator rights in one go; returns the exit code or {@link #DECLINED}. */
    public interface AdminRunner {
        int run(List<String> commandLines) throws InterruptedException;
    }

    public static final int DECLINED = Integer.MIN_VALUE;

    /** @param declined the UAC prompt was refused, so the admin part did not run */
    public record Outcome(List<Tweak> done, List<Tweak> failed, boolean declined) {}

    /** One registry operation: set a value, delete a value (value == null) or delete a key. */
    record Op(Registry.Hive hive, String key, String name, Object value, boolean deleteKey) {
        static Op set(Registry.Hive h, String key, String name, Object v) {
            return new Op(h, key, name, v, false);
        }

        static Op delete(Registry.Hive h, String key, String name) {
            return new Op(h, key, name, null, false);
        }

        static Op deleteKey(Registry.Hive h, String key) {
            return new Op(h, key, null, null, true);
        }
    }

    private final Registry reg;
    private final TweakBackup backup;
    private final boolean admin;
    private final AdminRunner runner;

    public TweakEngine(Registry reg, TweakBackup backup, boolean admin, AdminRunner runner) {
        this.reg = reg;
        this.backup = backup;
        this.admin = admin;
        this.runner = runner;
    }

    public Tweak.State state(Tweak t) {
        int on = 0;
        for (RegValue v : t.values()) if (v.isOn(reg.get(v.hive(), v.key(), v.name()))) on++;
        return on == t.values().size() ? Tweak.State.ON : on == 0 ? Tweak.State.OFF : Tweak.State.PARTIAL;
    }

    /** True when OptiCore changed it and remembers what was there before. */
    public boolean canRevert(Tweak t) {
        return backup.has(t.id());
    }

    /**
     * @param wanted tweak → true to turn on, false to turn off (put back what was saved, if anything was)
     */
    public Outcome apply(Map<Tweak, Boolean> wanted) throws InterruptedException {
        Map<Tweak, List<Op>> plan = new LinkedHashMap<>();
        for (Map.Entry<Tweak, Boolean> e : wanted.entrySet()) {
            Tweak t = e.getKey();
            List<Op> ops = e.getValue() ? onOps(t) : offOps(t); // before remember: off uses an existing backup
            backup.remember(t.id(), snapshot(t));
            plan.put(t, ops);
        }

        List<String> adminLines = new ArrayList<>();
        for (List<Op> ops : plan.values()) {
            for (Op op : ops) {
                if (!admin && RegValue.admin(op.hive(), op.key())) {
                    adminLines.add(regLine(op));
                } else {
                    try {
                        run(op);
                    } catch (RuntimeException ex) {
                        AppLog.warn("Registry change failed: " + op + ": " + ex.getMessage());
                    }
                }
            }
        }
        boolean declined = false;
        if (!adminLines.isEmpty()) {
            int code = runner.run(adminLines);
            declined = code == DECLINED;
            if (code != 0 && !declined) AppLog.warn("Admin tweak script exit code " + code);
        }

        List<Tweak> done = new ArrayList<>();
        List<Tweak> failed = new ArrayList<>();
        for (Map.Entry<Tweak, Boolean> e : wanted.entrySet()) {
            Tweak t = e.getKey();
            (reached(plan.get(t)) ? done : failed).add(t);
            if (isAsSaved(t)) backup.forget(t.id()); // everything is as before OptiCore: nothing to put back
        }
        return new Outcome(List.copyOf(done), List.copyOf(failed), declined);
    }

    /** Did every operation really happen, by reading the registry again. */
    private boolean reached(List<Op> ops) {
        for (Op op : ops) {
            if (!op.deleteKey() && !RegValue.same(reg.get(op.hive(), op.key(), op.name()), op.value())) return false;
        }
        return true;
    }

    private boolean isAsSaved(Tweak t) {
        for (TweakBackup.Saved s : backup.get(t.id())) {
            Object now = reg.get(Registry.Hive.valueOf(s.hive()), s.key(), s.name());
            RegValue v = find(t, s);
            Object was = v != null && v.on() instanceof RegValue.Bit b && s.decoded() instanceof byte[] x ? RegValue.Bit.like(b, x) : s.decoded();
            if (!RegValue.same(now, was)) return false;
        }
        return true;
    }

    private static RegValue find(Tweak t, TweakBackup.Saved s) {
        return t.values().stream().filter(x -> x.key().equals(s.key()) && x.name().equals(s.name())).findFirst().orElse(null);
    }

    private Object stored(RegValue v) {
        return reg.get(v.hive(), v.key(), v.name());
    }

    /** The current values, as they will be put back later. */
    List<TweakBackup.Saved> snapshot(Tweak t) {
        List<TweakBackup.Saved> out = new ArrayList<>();
        for (RegValue v : t.values()) {
            boolean keyExisted = v.ownKey() == null || reg.keyExists(v.hive(), v.ownKey());
            out.add(TweakBackup.Saved.of(v, reg.get(v.hive(), v.key(), v.name()), keyExisted));
        }
        return out;
    }

    List<Op> onOps(Tweak t) {
        List<Op> ops = new ArrayList<>();
        for (RegValue v : t.values()) ops.add(Op.set(v.hive(), v.key(), v.name(), RegValue.toWrite(v.on(), stored(v))));
        return ops;
    }

    List<Op> offOps(Tweak t) {
        List<Op> ops = new ArrayList<>();
        List<TweakBackup.Saved> saved = backup.get(t.id());
        if (!saved.isEmpty()) {
            for (TweakBackup.Saved s : saved) {
                Registry.Hive h = Registry.Hive.valueOf(s.hive());
                RegValue v = find(t, s);
                if (s.decoded() == null) {
                    ops.add(Op.delete(h, s.key(), s.name()));
                    if (v != null && v.ownKey() != null && !s.keyExisted()) addKeyDeletes(ops, v);
                } else if (v != null && v.on() instanceof RegValue.Bit b && s.decoded() instanceof byte[] x) {
                    ops.add(Op.set(h, s.key(), s.name(), RegValue.Bit.like(b, x).applyTo(stored(v)))); // the other bits may have changed since
                } else {
                    ops.add(Op.set(h, s.key(), s.name(), s.decoded()));
                }
            }
            return ops;
        }
        for (RegValue v : t.values()) {
            if (v.off() == null) {
                ops.add(Op.delete(v.hive(), v.key(), v.name()));
                if (v.ownKey() != null) addKeyDeletes(ops, v);
            } else {
                ops.add(Op.set(v.hive(), v.key(), v.name(), RegValue.toWrite(v.off(), stored(v))));
            }
        }
        return ops;
    }

    /** The value's own key and the tweak's key above it, innermost first. */
    private static void addKeyDeletes(List<Op> ops, RegValue v) {
        if (!v.key().equalsIgnoreCase(v.ownKey())) ops.add(Op.deleteKey(v.hive(), v.key()));
        ops.add(Op.deleteKey(v.hive(), v.ownKey()));
    }

    private void run(Op op) {
        if (op.deleteKey()) reg.deleteKey(op.hive(), op.key());
        else if (op.value() == null) reg.delete(op.hive(), op.key(), op.name());
        else reg.set(op.hive(), op.key(), op.name(), op.value());
    }

    /** The same change as a reg.exe line, for the elevated script. */
    static String regLine(Op op) {
        String key = "\"" + op.hive().shortName() + "\\" + op.key() + "\"";
        String name = op.name() == null || op.name().isEmpty() ? "/ve" : "/v \"" + op.name() + "\"";
        if (op.deleteKey()) return "reg delete " + key + " /f";
        if (op.value() == null) return "reg delete " + key + " " + name + " /f";
        if (op.value() instanceof Integer i) return "reg add " + key + " " + name + " /t REG_DWORD /d " + Integer.toUnsignedString(i) + " /f";
        if (op.value() instanceof byte[] b) return "reg add " + key + " " + name + " /t REG_BINARY /d " + hex(b) + " /f";
        return "reg add " + key + " " + name + " /t REG_SZ /d \"" + op.value() + "\" /f";
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
}
