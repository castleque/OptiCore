package com.winx.tools.tweaks.logic;

import com.winx.core.Elevated;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKLM;
import static org.junit.jupiter.api.Assertions.*;

/** No false "done", and everything OptiCore changed can be put back. */
class UndoTest {

    @TempDir Path dir;
    private final FakeRegistry reg = new FakeRegistry();

    private UndoStore undo() {
        return new UndoStore(dir.resolve("changes-backup.json"));
    }

    /** The real script in a real cmd, without administrator rights and with harmless lines only. */
    private static AdminScript plain() {
        return new AdminScript(20_000, (line, ms) -> {
            try {
                Process p = new ProcessBuilder("cmd.exe", "/c", line).start();
                assertTrue(p.waitFor(ms, TimeUnit.MILLISECONDS));
                return p.exitValue();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    // ------------------------------------------------------------ admin script

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void scriptReportsTheCodeOfEveryLine() throws Exception {
        AdminScript.Result r = plain().runEach(List.of("cmd /c exit 0", "cmd /c exit 5", "cmd /c exit 3010"));
        assertEquals(List.of(0, 5, 3010), r.codes());
        assertTrue(r.ok(0));
        assertFalse(r.ok(1));
        assertTrue(r.ok(2), "3010 = done, restart needed");
        assertEquals(5, r.code());
        assertEquals(0, plain().run(List.of("cmd /c exit 0")));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void percentInANameStaysAsItIs() throws Exception {
        // would be empty (code 1) if cmd replaced the variable
        assertEquals(0, plain().run(List.of("powershell -NoProfile -Command \"if ('%WINDIR%' -eq ('%'+'WINDIR'+'%')) { exit 0 } else { exit 1 }\"")));
    }

    /** Same command with the two Windows calls replaced: nothing is created on the computer running the tests. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void restorePointIsCheckedNotAssumed() throws Exception {
        String list = "$script:n=7; function Get-ComputerRestorePoint { [pscustomobject]@{SequenceNumber=$script:n} }; ";
        assertEquals(0, restorePoint(list + "function Checkpoint-Computer { $script:n=8 }; "));
        assertEquals(Windows.RESTORE_POINT_SKIPPED, restorePoint(list + "function Checkpoint-Computer { }; "));
        assertEquals(1, restorePoint(list + "function Checkpoint-Computer { throw 'off' }; "));
        assertEquals(1, restorePoint("function Get-ComputerRestorePoint { }; function Checkpoint-Computer { }; "));
    }

    private static int restorePoint(String fakes) throws Exception {
        return plain().run(List.of(Windows.restorePointCommand().replace("-Command \"", "-Command \"" + fakes)));
    }

    @Test
    void declinedAndUnfinishedScriptsAreNotSuccess() throws Exception {
        assertEquals(TweakEngine.DECLINED, new AdminScript(1000, (l, ms) -> Elevated.DECLINED).run(List.of("x")));
        AdminScript.Result r = new AdminScript(1000, (l, ms) -> -1).runEach(List.of("x", "y"));
        assertEquals(List.of(-1, -1), r.codes());
        assertNotEquals(0, r.code());
    }

    // ------------------------------------------------------------ registry switches

    @Test
    void partialFailureKeepsTheSavedValues() throws Exception {
        Tweak t = Tweak.of("mixed", Section.BASIC, "t", "a").dword(HKCU, "A", "x", 1, 0, 0).dword(HKLM, "B", "y", 1, 0, 0).build();
        reg.set(HKCU, "A", "x", 42);
        reg.hklmReadOnly = true;
        TweakEngine e = new TweakEngine(reg, new TweakBackup(dir.resolve("t.json")), false, l -> 1);
        assertEquals(List.of(t), e.apply(Map.of(t, true)).failed());
        assertEquals(1, reg.get(HKCU, "A", "x"));
        assertTrue(e.canRevert(t), "one value was changed: its original must survive");
        assertEquals(List.of(t), e.apply(Map.of(t, false)).done());
        assertEquals(42, reg.get(HKCU, "A", "x"));
        assertFalse(e.canRevert(t));
    }

    @Test
    void turningOffSomethingThatWasOnCanBePutBackToo() throws Exception {
        Tweak t = TweakCatalog.retired().stream().filter(x -> x.id().equals("menu-delay")).findFirst().orElseThrow();
        reg.set(HKCU, "Control Panel\\Desktop", "MenuShowDelay", "100");
        TweakEngine e = new TweakEngine(reg, new TweakBackup(null), true, l -> 0);
        e.apply(Map.of(t, false));
        assertEquals("400", reg.get(HKCU, "Control Panel\\Desktop", "MenuShowDelay"));
        assertTrue(e.canRevert(t));
        assertEquals(List.of(t), e.apply(Map.of(t, false)).done()); // «Вернуть всё как было»
        assertEquals("100", reg.get(HKCU, "Control Panel\\Desktop", "MenuShowDelay"));
        assertFalse(e.canRevert(t));
    }

    /** A caption is drawn when the group changes, so a split group would be named twice. */
    @Test
    void settingsStandInNamedGroups() {
        assertEquals(List.of("Игры", "Мышь и клавиатура", "Проводник и файлы", "Панель задач", "Меню и буфер обмена"), captions(Section.BASIC));
        assertEquals(List.of("Оформление", "Окна программ", "Панель задач", "Советы и подсказки", "Рабочий стол"), captions(Section.CUSTOM));
        assertEquals("Проводник и файлы", TweakCatalog.find("explorer-this-pc").orElseThrow().group());
    }

    private static List<String> captions(Section s) {
        List<String> runs = new ArrayList<>();
        for (Tweak t : TweakCatalog.of(s)) {
            assertNotNull(t.group(), t.id());
            if (runs.isEmpty() || !runs.get(runs.size() - 1).equals(t.group())) runs.add(t.group());
        }
        return runs;
    }

    /** The shadow is one bit of a value that holds a dozen other settings. */
    @Test
    void oneBitChangesAndTheRestStays() throws Exception {
        Tweak t = TweakCatalog.find("window-shadow-off").orElseThrow();
        String key = "Control Panel\\Desktop";
        reg.set(HKCU, key, "UserPreferencesMask", new byte[]{(byte) 0x9E, 0x1E, 0x07, (byte) 0x80, 0x12, 0, 0, 0});
        TweakEngine e = new TweakEngine(reg, new TweakBackup(null), false, l -> 0);
        assertEquals(Tweak.State.OFF, e.state(t));
        assertEquals(List.of(t), e.apply(Map.of(t, true)).done());
        assertArrayEquals(new byte[]{(byte) 0x9E, 0x1E, 0x03, (byte) 0x80, 0x12, 0, 0, 0}, (byte[]) reg.get(HKCU, key, "UserPreferencesMask"));
        assertEquals(Tweak.State.ON, e.state(t));

        reg.set(HKCU, key, "UserPreferencesMask", new byte[]{(byte) 0x90, 0x12, 0x03, (byte) 0x80, 0x10, 0, 0, 0}); // Windows changed other effects
        assertEquals(List.of(t), e.apply(Map.of(t, false)).done());
        assertArrayEquals(new byte[]{(byte) 0x90, 0x12, 0x07, (byte) 0x80, 0x10, 0, 0, 0}, (byte[]) reg.get(HKCU, key, "UserPreferencesMask"));
        assertFalse(e.canRevert(t));
    }

    @Test
    void userPolicyKeysNeedAdministratorRights() {
        assertTrue(TweakCatalog.find("bing-off").orElseThrow().admin());
        assertFalse(TweakCatalog.find("show-ext").orElseThrow().admin());
    }

    @Test
    void nothingChangesWhenTheBackupCannotBeSaved() throws Exception {
        Path file = Files.writeString(dir.resolve("not-a-folder"), "x");
        TweakEngine e = new TweakEngine(reg, new TweakBackup(file.resolve("b.json")), true, l -> 0);
        Tweak t = TweakCatalog.find("show-ext").orElseThrow();
        assertThrows(IllegalStateException.class, () -> e.apply(Map.of(t, true)));
        assertNull(reg.get(HKCU, TweakCatalog.ADV, "HideFileExt"));
    }

    // ------------------------------------------------------------ undo store

    @Test
    void firstOriginalStaysUntilItIsBack() {
        UndoStore u = undo();
        u.before("k", "A");
        u.after("k", "B");
        u.before("k", "B");
        assertEquals("A", undo().original("k"), "read again from the file");
        u.after("k", "A");
        assertNull(u.original("k"));
        assertNull(undo().original("k"));
    }

    // ------------------------------------------------------------ power

    private static final class FakePower implements PowerControl.Api {
        final List<String> plans = new ArrayList<>(List.of("bal", "high"));
        String active = "bal";
        Power.Mode mode = Power.Mode.EFFICIENCY;
        boolean[] usb = {true, false};
        boolean hiber = true;
        boolean declineAdmin;

        @Override public List<Power.Scheme> schemes() { return plans.stream().map(p -> new Power.Scheme(p, p, p.equals(active))).toList(); }
        @Override public boolean activate(String g) { if (plans.contains(g)) active = g; return plans.contains(g); }
        @Override public String addUltimate() { plans.add("ult"); return "ult"; }
        @Override public boolean delete(String g) { return !g.equals(active) && plans.remove(g); }
        @Override public Power.Mode mode() { return mode; }
        @Override public boolean setMode(Power.Mode m) { mode = m; return true; }
        @Override public boolean[] usb(String s) { return usb.clone(); }
        @Override public boolean setUsb(String s, boolean ac, boolean dc) { usb = new boolean[]{ac, dc}; return true; }
        final Map<Power.Timeout, long[]> timeouts = new java.util.EnumMap<>(Map.of(Power.Timeout.SCREEN, new long[]{600, 300},
                Power.Timeout.SLEEP, new long[]{0, 900}));
        @Override public long[] timeout(String s, Power.Timeout t) { return timeouts.get(t).clone(); }
        @Override public boolean setTimeout(String s, Power.Timeout t, long ac, long dc) { timeouts.put(t, new long[]{ac, dc}); return true; }
        @Override public boolean hibernation() { return hiber; }
        @Override public int setHibernation(boolean on) { if (declineAdmin) return TweakEngine.DECLINED; hiber = on; return 0; }
    }

    @Test
    void allPowerChangesGoBack() throws Exception {
        FakePower f = new FakePower();
        PowerControl p = new PowerControl(f, undo());
        assertFalse(p.canRestore());
        assertTrue(p.setUsb(false));
        assertTrue(p.setTimeout(Power.Timeout.SCREEN, 1200, 60));
        assertTrue(p.setTimeout(Power.Timeout.SLEEP, 0, 0));
        assertTrue(p.addUltimate());
        assertTrue(p.activate("ult"));
        assertTrue(p.setMode(Power.Mode.PERFORMANCE));
        assertEquals(0, p.setHibernation(false));
        assertTrue(p.canRestore());

        assertEquals(List.of(), new PowerControl(f, undo()).restore()); // after a restart of OptiCore
        assertEquals("bal", f.active);
        assertEquals(List.of("bal", "high"), f.plans);
        assertEquals(Power.Mode.EFFICIENCY, f.mode);
        assertArrayEquals(new boolean[]{true, false}, f.usb);
        assertArrayEquals(new long[]{600, 300}, f.timeouts.get(Power.Timeout.SCREEN));
        assertArrayEquals(new long[]{0, 900}, f.timeouts.get(Power.Timeout.SLEEP));
        assertTrue(f.hiber);
        assertTrue(undo().all("power.").isEmpty());
    }

    @Test
    void declinedHibernationIsNotRemembered() throws Exception {
        FakePower f = new FakePower();
        f.declineAdmin = true;
        PowerControl p = new PowerControl(f, undo());
        assertEquals(TweakEngine.DECLINED, p.setHibernation(false));
        assertFalse(p.canRestore());
    }

    // ------------------------------------------------------------ tasks, components, startup

    @Test
    void taskResultIsReadBackFromWindows() throws Exception {
        Tasks.Task a = new Tasks.Task("\\", "A", true, "", null);
        Tasks.Task b = new Tasks.Task("\\", "B", true, "", null);
        UndoStore u = undo();
        Tasks.Outcome r = Tasks.set(u, l -> 1, () -> List.of(new Tasks.Task("\\", "A", false, "", null), b), Map.of(a, false, b, false));
        assertEquals(List.of(b), r.failed());
        assertEquals("true", u.original(a.undoKey()));
        assertNull(u.original(b.undoKey()));
    }

    @Test
    void componentResultComesFromDism() throws Exception {
        Features.Feature f = Features.KNOWN.get(0);
        UndoStore u = undo();
        Features.Outcome declined = Features.set(u, new AdminScript(1000, (l, ms) -> Elevated.DECLINED), Map.of(f, false));
        assertTrue(declined.declined());
        assertEquals(List.of(f), declined.failed());
        assertNull(u.original(f.undoKey()));
    }

    @Test
    void startupRemembersHowItWas() throws Exception {
        reg.set(HKCU, Startup.RUN, "Steam", "steam.exe");
        UndoStore u = undo();
        Startup.Entry e = Startup.list(reg).stream().filter(x -> x.name().equals("Steam")).findFirst().orElseThrow();
        assertEquals(List.of(), Startup.set(reg, u, l -> 0, false, Map.of(e, false)));
        assertEquals("true", u.original(e.undoKey()));
        Startup.set(reg, u, l -> 0, false, Map.of(e, true));
        assertNull(u.original(e.undoKey()));
    }
}
