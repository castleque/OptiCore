package com.winx.tools.tweaks.logic;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKLM;
import static org.junit.jupiter.api.Assertions.*;

class TweaksTest {

    @TempDir Path dir;

    private final FakeRegistry reg = new FakeRegistry();
    private final List<String> adminLines = new ArrayList<>();

    private TweakEngine engine(boolean admin, int adminCode) {
        return new TweakEngine(reg, new TweakBackup(dir.resolve("tweaks-backup.json")), admin, lines -> {
            adminLines.addAll(lines);
            return adminCode;
        });
    }

    private static Tweak tweak(String id) {
        return TweakCatalog.find(id).orElseThrow();
    }

    // ------------------------------------------------------------ engine

    @Test
    void missingValueUsesWindowsDefault() {
        TweakEngine e = engine(true, 0);
        assertEquals(Tweak.State.OFF, e.state(tweak("show-ext")));       // HideFileExt missing = hidden
        reg.set(HKCU, TweakCatalog.ADV, "HideFileExt", 0);
        assertEquals(Tweak.State.ON, e.state(tweak("show-ext")));
        assertEquals(Tweak.State.ON, e.state(tweak("game-mode")));      // missing = game mode on
    }

    @Test
    void turningOnThenOffPutsBackExactlyWhatWasThere() throws Exception {
        reg.set(HKCU, TweakCatalog.ADV, "HideFileExt", 7); // something unusual
        TweakEngine e = engine(true, 0);
        Tweak t = tweak("show-ext");
        TweakEngine.Outcome on = e.apply(Map.of(t, true));
        assertEquals(List.of(t), on.done());
        assertEquals(0, reg.get(HKCU, TweakCatalog.ADV, "HideFileExt"));
        assertTrue(e.canRevert(t));

        // a fresh engine reads the backup file
        TweakEngine again = engine(true, 0);
        assertTrue(again.canRevert(t));
        again.apply(Map.of(t, false));
        assertEquals(7, reg.get(HKCU, TweakCatalog.ADV, "HideFileExt"));
        assertFalse(again.canRevert(t));
    }

    @Test
    void valueThatWasMissingIsDeletedAgain() throws Exception {
        TweakEngine e = engine(true, 0);
        Tweak t = tweak("clock-seconds");
        e.apply(Map.of(t, true));
        assertEquals(1, reg.get(HKCU, TweakCatalog.ADV, "ShowSecondsInSystemClock"));
        e.apply(Map.of(t, false));
        assertNull(reg.get(HKCU, TweakCatalog.ADV, "ShowSecondsInSystemClock"));
    }

    @Test
    void secondTurnOnKeepsTheFirstBackup() throws Exception {
        reg.set(HKCU, TweakCatalog.PERSONALIZE, "AppsUseLightTheme", 1);
        reg.set(HKCU, TweakCatalog.PERSONALIZE, "SystemUsesLightTheme", 1);
        TweakEngine e = engine(true, 0);
        Tweak t = tweak("dark-theme");
        e.apply(Map.of(t, true));
        reg.set(HKCU, TweakCatalog.PERSONALIZE, "AppsUseLightTheme", 1); // the user changed it back in Settings
        e.apply(Map.of(t, true));
        e.apply(Map.of(t, false));
        assertEquals(1, reg.get(HKCU, TweakCatalog.PERSONALIZE, "AppsUseLightTheme"));
    }

    @Test
    void classicMenuKeyIsRemovedCompletely() throws Exception {
        TweakEngine e = engine(true, 0);
        Tweak t = tweak("classic-menu");
        assertEquals(Tweak.State.OFF, e.state(t));
        e.apply(Map.of(t, true));
        assertEquals(Tweak.State.ON, e.state(t));
        assertEquals("", reg.get(HKCU, TweakCatalog.CLASSIC_MENU + "\\InprocServer32", ""));
        e.apply(Map.of(t, false));
        assertEquals(Tweak.State.OFF, e.state(t));
        assertFalse(reg.keyExists(HKCU, TweakCatalog.CLASSIC_MENU));
    }

    @Test
    void machineWideValuesGoToOneAdminScript() throws Exception {
        reg.hklmReadOnly = true;
        TweakEngine e = engine(false, TweakEngine.DECLINED);
        Map<Tweak, Boolean> wanted = new LinkedHashMap<>();
        wanted.put(tweak("telemetry-min"), true);
        wanted.put(tweak("activity-off"), true);
        wanted.put(tweak("show-ext"), true);
        TweakEngine.Outcome r = e.apply(wanted);
        assertEquals(3, adminLines.size()); // 1 + 2 values, one script
        assertTrue(adminLines.get(0).startsWith("reg add \"HKLM\\SOFTWARE\\Policies\\Microsoft\\Windows\\DataCollection\" /v \"AllowTelemetry\" /t REG_DWORD /d 1 /f"),
                adminLines.get(0));
        assertTrue(r.declined());
        assertEquals(List.of(tweak("show-ext")), r.done()); // the user part still happened
        assertEquals(2, r.failed().size());
        assertFalse(e.canRevert(tweak("telemetry-min")), "nothing changed, nothing to put back");
    }

    @Test
    void regLines() {
        assertEquals("reg delete \"HKLM\\A\\B\" /v \"X\" /f", TweakEngine.regLine(TweakEngine.Op.delete(HKLM, "A\\B", "X")));
        assertEquals("reg add \"HKCU\\K\" /ve /t REG_SZ /d \"\" /f", TweakEngine.regLine(TweakEngine.Op.set(HKCU, "K", "", "")));
        assertEquals("reg add \"HKLM\\K\" /v \"N\" /t REG_BINARY /d 0300ff /f",
                TweakEngine.regLine(TweakEngine.Op.set(HKLM, "K", "N", new byte[]{3, 0, (byte) 0xff})));
        assertEquals("reg delete \"HKCU\\K\" /f", TweakEngine.regLine(TweakEngine.Op.deleteKey(HKCU, "K")));
        assertEquals("reg add \"HKLM\\K\" /v \"N\" /t REG_DWORD /d 4294967295 /f", TweakEngine.regLine(TweakEngine.Op.set(HKLM, "K", "N", -1)));
    }

    // ------------------------------------------------------------ catalog safety

    @Test
    void catalogIsSaneAndNeverTouchesProtection() {
        Set<String> ids = new HashSet<>();
        for (Tweak t : TweakCatalog.all()) {
            assertTrue(ids.add(t.id()), "duplicate id " + t.id());
            assertFalse(t.values().isEmpty(), t.id());
            assertFalse(t.about().isBlank(), t.id());
            for (RegValue v : t.values()) {
                String path = (v.key() + "\\" + v.name()).toLowerCase();
                for (String bad : List.of("windows defender", "enablelua", "smartscreen", "firewall", "consentprompt",
                        "windowsupdate\\au", "nouautoupdate", "disableantispyware", "tamper")) {
                    assertFalse(path.contains(bad), t.id() + " touches " + bad);
                }
                assertNotNull(v.on(), t.id());
            }
        }
        for (Section s : List.of(Section.BASIC, Section.SECURITY, Section.CUSTOM, Section.POWER, Section.BACKGROUND)) {
            assertFalse(TweakCatalog.of(s).isEmpty(), s.name());
        }
    }

    @Test
    void windows11OnlyTweaksAreHiddenOnWindows10() {
        Tweak t = tweak("taskbar-left");
        assertFalse(t.supported(19045));
        assertTrue(t.supported(26100));
        assertTrue(tweak("show-ext").supported(19045));
    }

    // ------------------------------------------------------------ power

    @Test
    void powerPlansInRussianAndEnglish() {
        List<Power.Scheme> ru = Power.parseList("""
                Существующие схемы управления питанием (* Активный)
                -----------------------------------
                GUID схемы питания: 381b4222-f694-41f0-9685-ff5bb260df2e  (Сбалансированная) *
                GUID схемы питания: 8c5e7fda-e8bf-4a96-9a85-a6e23a8c635c  (Высокая производительность)
                """);
        assertEquals(2, ru.size());
        assertTrue(ru.get(0).active());
        assertEquals("Высокая производительность", ru.get(1).name());
        List<Power.Scheme> en = Power.parseList("Power Scheme GUID: e9a42b02-d5df-448d-aa00-03f14749eb61  (Ultimate Performance)");
        assertTrue(Power.hasUltimate(en));
        assertFalse(Power.hasUltimate(ru));
    }

    @Test
    void usbSuspendIndexes() {
        boolean[] v = Power.parseIndexes("""
                    GUID параметра питания: 48e6b7a6-50f5-4782-a5d4-53bb8f07e226  (Параметр временного отключения USB)
                      Возможный индекс параметра: 000
                      Текущий индекс параметра питания от сети: 0x00000001
                      Текущий индекс параметра питания от батареи: 0x00000000
                """);
        assertArrayEquals(new boolean[]{true, false}, v);
        assertNull(Power.parseIndexes("nothing"));
    }

    // ------------------------------------------------------------ startup

    @Test
    void startupFlagsLikeTaskManager() {
        assertTrue(Startup.enabled(null));
        assertTrue(Startup.enabled(new byte[]{2, 0, 0, 0}));
        assertTrue(Startup.enabled(new byte[]{6, 0}));
        assertFalse(Startup.enabled(new byte[]{3, 0, 0, 0}));
        byte[] off = Startup.flag(false, Instant.parse("2026-12-12T00:00:00Z"));
        assertEquals(12, off.length);
        assertFalse(Startup.enabled(off));
        assertTrue(Startup.enabled(Startup.flag(true, Instant.now())));
    }

    @Test
    void startupSwitchesThroughStartupApproved() throws Exception {
        reg.set(HKCU, Startup.RUN, "Steam", "\"C:\\Steam\\steam.exe\" -silent");
        reg.set(HKLM, Startup.RUN, "Everything", "C:\\Everything.exe -startup");
        List<Startup.Entry> list = Startup.list(reg).stream().filter(e -> !e.where().startsWith("папка")).toList();
        assertEquals(2, list.size());
        assertTrue(list.stream().allMatch(Startup.Entry::enabled));
        reg.hklmReadOnly = true;
        Map<Startup.Entry, Boolean> wanted = new LinkedHashMap<>();
        list.forEach(e -> wanted.put(e, false));
        List<Startup.Entry> failed = Startup.set(reg, new UndoStore(null), lines -> {
            adminLines.addAll(lines);
            return 0;
        }, false, wanted);
        assertEquals(1, failed.size()); // the HKLM one waits for the (fake) admin script
        assertEquals("Everything", failed.get(0).name());
        assertTrue(adminLines.get(0).contains("StartupApproved\\Run\" /v \"Everything\" /t REG_BINARY /d 03000000"), adminLines.get(0));
        assertFalse(Startup.list(reg).stream().filter(e -> e.name().equals("Steam")).findFirst().orElseThrow().enabled());
    }

    // ------------------------------------------------------------ tasks, features, devices, apps, nvidia, security

    @Test
    void tasksShowTelemetryAndOtherProgramsButNotOurOwn() {
        List<Tasks.Task> all = Tasks.parse("""
                [{"TaskPath":"\\\\Microsoft\\\\Windows\\\\Customer Experience Improvement Program\\\\","TaskName":"Consolidator","State":"Ready","Author":"Microsoft"},
                 {"TaskPath":"\\\\Microsoft\\\\Windows\\\\Defrag\\\\","TaskName":"ScheduledDefrag","State":"Ready","Author":"Microsoft"},
                 {"TaskPath":"\\\\","TaskName":"OptiCore AutoClean","State":"Ready","Author":"x"},
                 {"TaskPath":"\\\\","TaskName":"CreateExplorerShellUnelevatedTask","State":"Ready","Author":"x"},
                 {"TaskPath":"\\\\GoogleUser\\\\","TaskName":"GoogleUpdaterTaskUser{610335E0-4626-47CA-81A7-ECB8D9EDC865}","State":"Disabled","Author":"Google"}]
                """);
        List<Tasks.Task> shown = Tasks.shown(all);
        assertEquals(2, shown.size());
        assertEquals("Программа улучшения качества", shown.get(0).known().title());
        assertFalse(shown.get(1).enabled());
        assertTrue(Tasks.commands(Map.of(shown.get(0), false)).get(0)
                .equals("schtasks /change /tn \"\\Microsoft\\Windows\\Customer Experience Improvement Program\\Consolidator\" /disable"));
    }

    @Test
    void featureStates() {
        Map<String, Features.State> m = Features.parse("[{\"Name\":\"SMB1Protocol\",\"InstallState\":2},{\"Name\":\"NetFx3\",\"InstallState\":1},"
                + "{\"Name\":\"DirectPlay\",\"InstallState\":3}]");
        assertEquals(Features.State.OFF, m.get("SMB1Protocol"));
        assertEquals(Features.State.ON, m.get("NetFx3"));
        assertEquals(Features.State.ABSENT, m.get("DirectPlay"));
        Features.Feature smb = Features.KNOWN.get(0);
        assertEquals("dism /online /disable-feature /featurename:SMB1Protocol /norestart", Features.command(smb, false));
        assertTrue(Features.command(smb, true).contains("/enable-feature /featurename:SMB1Protocol /all"));
    }

    @Test
    void deviceProblemsInPlainWords() {
        List<Devices.Problem> p = Devices.parseProblems("{\"Name\":\"Ethernet-контроллер\",\"PNPClass\":null,\"ConfigManagerErrorCode\":28}");
        assertEquals(1, p.size());
        assertEquals("драйвер не установлен", p.get(0).text());
        assertEquals("ошибка 99", Devices.explain(99));
    }

    @Test
    void debloatListIsSafe() {
        Set<String> names = Debloat.parseNames("[{\"Name\":\"Microsoft.BingNews\"},{\"Name\":\"Microsoft.WindowsStore\"},{\"Name\":\"MSTeams\"}]");
        assertEquals(List.of("Новости (Microsoft Start)", "Microsoft Teams"), Debloat.present(names).stream().map(Debloat.App::title).toList());
        for (Debloat.App a : Debloat.KNOWN) {
            for (String keep : List.of("WindowsStore", "StorePurchaseApp", "Photos", "WindowsCalculator", "MicrosoftEdge", "WebView",
                    "Xbox.TCUI", "XboxIdentityProvider", "XboxGamingOverlay", "DesktopAppInstaller", "SecHealthUI", "VCLibs", "UI.Xaml", "NET.Native")) {
                assertFalse(a.pkg().contains(keep), a.pkg() + " must never be removed");
            }
        }
    }

    @Test
    void nvidiaVersionAndGpuChoice() {
        assertEquals("562.47", Nvidia.driverVersion("32.0.15.6247"));
        assertEquals("621.47", Nvidia.driverVersion("32.0.16.2147"));
        assertEquals("x", Nvidia.driverVersion("x"));
        assertEquals(Nvidia.Pref.HIGH, Nvidia.parsePref("GpuPreference=2;"));
        assertEquals(Nvidia.Pref.SAVING, Nvidia.parsePref("SwapEffectUpgradeEnable=1;GpuPreference=1;"));
        assertEquals(Nvidia.Pref.AUTO, Nvidia.parsePref("SwapEffectUpgradeEnable=1;"));
        Nvidia.setPref(reg, "C:\\Games\\game.exe", Nvidia.Pref.HIGH);
        reg.set(HKCU, Nvidia.GPU_PREFS, "DirectXUserGlobalSettings", "VRROptimizeEnable=0;");
        assertEquals(List.of(new Nvidia.AppPref("C:\\Games\\game.exe", Nvidia.Pref.HIGH)), Nvidia.prefs(reg));
    }

    @Test
    void securityStatusReadsWithoutChanging() {
        var o = JsonParser.parseString("{\"av\":true,\"rt\":true,\"age\":0,\"tamper\":false,\"fwOk\":true,\"fw\":\"\"}").getAsJsonObject();
        reg.set(HKLM, "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Explorer", "SmartScreenEnabled", "Off");
        List<SecurityStatus.Check> c = SecurityStatus.build(o, reg);
        assertTrue(c.stream().anyMatch(x -> x.title().equals("Защитник Windows") && x.ok()));
        assertTrue(c.stream().anyMatch(x -> x.title().equals("Защита от подделки") && !x.ok()));
        assertTrue(c.stream().anyMatch(x -> x.title().equals("SmartScreen") && !x.ok()));
        assertTrue(c.stream().anyMatch(x -> x.title().startsWith("Контроль учётных записей") && x.ok()));
        var other = JsonParser.parseString("{\"other\":\"Kaspersky\"}").getAsJsonObject();
        assertEquals("Kaspersky (сторонний антивирус)", SecurityStatus.build(other, reg).get(0).detail());
    }
}
