package com.winx.core;

/**
 * Application settings, stored as {@code settings.json}. Fields have defaults, so a
 * file written by an older version (with fields missing) still loads correctly.
 * Tools add their own nested sections in later stages.
 */
public final class Settings {

    public Ui ui = new Ui();
    public WindowState window = new WindowState();
    public Sorter sorter = new Sorter();
    public Cleaner cleaner = new Cleaner();
    public Network network = new Network();
    public Benchmark benchmark = new Benchmark();
    public Boot boot = new Boot();
    public Preview preview = new Preview();
    public Clipboard clipboard = new Clipboard();
    public Transfer transfer = new Transfer();
    /** Tools that work without the window start together with Windows. */
    public boolean autostart = true;
    /** The message "OptiCore goes on working near the clock" was shown. */
    public boolean trayExplained = false;

    /** Files to the phone and back. */
    public static final class Transfer {
        /** Stay in touch with the phone when the window is closed. */
        public boolean enabled = false;
        /** How phones recognise this computer; made at the first use. */
        public String id;
        /** Folder for received files; null = OptiCore inside Downloads. */
        public String folder;
        /** What is copied here appears in the clipboard of the phone. */
        public boolean clipboard = false;
        /** A link shared from the phone opens in the browser. */
        public boolean openLinks = true;
    }

    /** History of the clipboard. */
    public static final class Clipboard {
        public static final String KEY = "Ctrl+Alt+V";
        /** 0 = never deleted. */
        public static final java.util.List<Integer> KEEP_DAYS = java.util.List.of(7, 30, 90, 365, 0);
        public boolean enabled = false;
        public String key = KEY;
        public int keepDays = 90;
        /** «Сейф» locks itself after so many idle minutes; 0 = only by hand. */
        public static final java.util.List<Integer> VAULT_LOCK = java.util.List.of(5, 15, 30, 0);
        public int vaultLockMinutes = 15;
        /** The note «Новое: Сейф» was seen. */
        public boolean vaultSeen = false;
    }

    /** Quick look at the file selected in Explorer. */
    public static final class Preview {
        public static final String KEY = "Space";
        public boolean enabled = false;
        public String key = KEY;
        /** Loudness of music and video, 0–1. */
        public double volume = 0.7;
    }

    /** Last known state of the boot screen: only an administrator may read it. Null = never seen. */
    public static final class Boot {
        public Boolean logoOff;
        public Boolean animationOff;
    }

    /** Benchmark screen: last choices of the test and the stress load. */
    public static final class Benchmark {
        /** Test names of {@code BenchTest}; null = all. */
        public java.util.List<String> tests;
        /** Threads of the all-core test; 0 = all. */
        public int threads = 0;
        /** Drive root, e.g. "C:\"; null = system drive. */
        public String disk;
        public int fileMb = 1024;
        public int repeats = 3;

        public boolean stressCpu = true;
        public int stressThreads = 0;
        /** CpuTask name; null = all four in turn. */
        public String stressTask;
        public boolean stressRam = false;
        public int stressRamMb = 1024;
        public boolean stressDisk = false;
        public boolean stressDiskWrite = false;
        /** Pause to cool down between the CPU tests and after them, seconds: 0, 15, 30 or 60. */
        public int cooldownSec = 0;
        /** The test list was saved by 5.3 or later, which knows 4K with queue 32. */
        public boolean testsV53 = false;
        /** Stress test ends at the first calculation or memory error. */
        public boolean stressStopOnError = true;
        public int stressMinutes = 5;
    }

    /** Internet test (SRS 6.3). */
    public static final class Network {
        /** Speed test server; Cloudflare-compatible endpoints {@code __down} and {@code __up}. */
        public String server = "https://speed.cloudflare.com";
        /** Last values of the advanced launch. */
        public NetworkAdvanced advanced = new NetworkAdvanced();
        /** Connection monitor length in minutes; 0 = until stopped. */
        public int monitorMinutes = 5;
        /** Own site added to the site check; empty = none. */
        public String customSite = "";
        /** The user's own DNS servers before OptiCore changed them: adapter name → addresses with commas, empty = automatic. */
        public java.util.Map<String, String> dnsBefore = new java.util.LinkedHashMap<>();
    }

    /** Advanced launch of the internet test; limits are applied in {@link #normalized()}. */
    public static final class NetworkAdvanced {
        public int pings = 20;
        public boolean bufferbloat = true;
        public boolean game = true;
        public int tickRate = 64;
        public int packetBytes = 1000;
        public boolean randomSize = false;
        public int gameSeconds = 10;
        public boolean download = true;
        public boolean upload = true;
        public int streams = 4;
        public int speedSeconds = 10;
    }

    /** Cleaner (SRS part 5). */
    public static final class Cleaner {
        /** Ticked category ids; null = the «Быстро» set. */
        public java.util.List<String> selected;
        /** Files younger than this are kept in categories where programs may still use them. */
        public int minAgeHours = 24;
        /** Automatic cleaning by a Windows scheduled task (never empties the Recycle Bin). */
        public Schedule schedule = weekly();

        private static Schedule weekly() {
            Schedule s = new Schedule();
            s.day = "SUNDAY";
            s.time = "12:00";
            return s;
        }
    }

    /** Downloads sorter (SRS part 4). */
    public static final class Sorter {
        /** Folder to sort; null means the user's Downloads folder. */
        public String folder;
        /** Language of the default folder names, set once. */
        public String folderLanguage;
        /** Put files with unknown extensions into «Другое». */
        public boolean includeOther = true;
        /** Old switch for month sub-folders; read once and moved into {@link #grouping}. */
        public boolean groupByMonth = false;
        /** Sub-folders inside each category: NONE, MONTH (Изображения\2026-12) or SITE (Архивы\github.com). */
        public String grouping;
        /** Rules by file name, checked before the extensions. */
        public java.util.List<NameRule> nameRules = new java.util.ArrayList<>();
        /** Category → extensions. Null means the defaults from the SRS. */
        public java.util.LinkedHashMap<String, java.util.List<String>> rules;
        /** Automatic sorting by a Windows scheduled task. */
        public Schedule schedule = new Schedule();
    }

    /** "Счёт*" → "Документы\Счета". */
    public static final class NameRule {
        public String pattern;
        public String folder;

        public NameRule() {}

        public NameRule(String pattern, String folder) {
            this.pattern = pattern;
            this.folder = folder;
        }
    }

    /** When the scheduled task sorts the folder on its own. */
    public static final class Schedule {
        public boolean enabled = false;
        /** Null = every day; otherwise a day of the week, e.g. "MONDAY". */
        public String day;
        /** Time of day, "HH:mm". */
        public String time = "18:00";
    }

    public static final class Ui {
        /** "ky", "ru" or "en"; null until chosen at the first start. */
        public String language;
        /** Show the short boot sequence on start. */
        public boolean bootSequence = true;
        /** Newest «Новости» entry the user has opened; an unseen newer one gets a НОВОЕ mark. */
        public String newsSeen;
        /** Ask GitHub now and then whether there is a newer version. */
        public boolean checkUpdates = true;
        /** Offer versions that are still being tried out, before everybody gets them. */
        public boolean testVersions = false;
        /** Sections of the menu on the left that are folded, by the name of the section: "OPTIMIZATION", "TOOLS". */
        public java.util.Set<String> foldedSections = new java.util.LinkedHashSet<>();
        /** Static CRT scanline overlay. Off by default to keep rendering cheap. */
        public boolean scanlines = false;
        /** White theme with black text; false = dark. */
        public boolean lightTheme = false;
        /** Pixel terminal font (WINX Terminal); false = plain monospace. Applied on restart. */
        public boolean pixelFont = true;
        /** Interface zoom on top of Windows scaling, 1.0 … 2.0 in steps of 0.25. */
        public double scale = 1.0;
        /** Status bar refresh period, seconds (2..10). */
        public int statusBarRefreshSec = 2;
    }

    public static final class WindowState {
        public static final double DEFAULT_WIDTH = 1200;
        public static final double DEFAULT_HEIGHT = 760;

        /** Null until the window has been closed once. */
        public Double x;
        public Double y;
        public double width = DEFAULT_WIDTH;
        public double height = DEFAULT_HEIGHT;
        public boolean maximized = false;
    }

    /** Clamps values that may have been edited by hand to a sane range. */
    public Settings normalized() {
        if (ui == null) ui = new Ui();
        if (ui.foldedSections == null) ui.foldedSections = new java.util.LinkedHashSet<>();
        if (window == null) window = new WindowState();
        if (sorter == null) sorter = new Sorter();
        if (sorter.rules != null && sorter.rules.isEmpty()) sorter.rules = null;
        if (cleaner == null) cleaner = new Cleaner();
        if (network == null) network = new Network();
        if (benchmark == null) benchmark = new Benchmark();
        if (boot == null) boot = new Boot();
        if (preview == null) preview = new Preview();
        if (transfer == null) transfer = new Transfer();
        if (transfer.id != null && !transfer.id.matches("[0-9a-f]{32}")) transfer.id = null;
        if (clipboard == null) clipboard = new Clipboard();
        if (Hotkey.parse(clipboard.key) == null) clipboard.key = Clipboard.KEY;
        if (!Clipboard.KEEP_DAYS.contains(clipboard.keepDays)) clipboard.keepDays = 90;
        if (Hotkey.parse(preview.key) == null) preview.key = Preview.KEY;
        if (!(preview.volume >= 0 && preview.volume <= 1)) preview.volume = 0.7;
        benchmark.fileMb = java.util.List.of(256, 1024, 4096).contains(benchmark.fileMb) ? benchmark.fileMb : 1024;
        benchmark.repeats = java.util.List.of(1, 3, 5).contains(benchmark.repeats) ? benchmark.repeats : 3;
        benchmark.threads = clamp(benchmark.threads, 0, 1024);
        benchmark.stressThreads = clamp(benchmark.stressThreads, 0, 1024);
        benchmark.stressRamMb = clamp(benchmark.stressRamMb, 256, 1 << 20);
        benchmark.stressMinutes = clamp(benchmark.stressMinutes, 0, 600);
        if (!java.util.List.of(0, 15, 30, 60).contains(benchmark.cooldownSec)) benchmark.cooldownSec = 0;
        if (network.advanced == null) network.advanced = new NetworkAdvanced();
        NetworkAdvanced a = network.advanced;
        a.pings = clamp(a.pings, 5, 100);
        a.tickRate = clamp(a.tickRate, 1, 128);
        a.packetBytes = clamp(a.packetBytes, 0, 65536);
        a.gameSeconds = clamp(a.gameSeconds, 3, 60);
        a.streams = clamp(a.streams, 1, 16);
        a.speedSeconds = clamp(a.speedSeconds, 5, 30);
        if (!java.util.List.of(0, 1, 5, 15, 30, 60).contains(network.monitorMinutes)) network.monitorMinutes = 5;
        if (network.dnsBefore == null) network.dnsBefore = new java.util.LinkedHashMap<>();
        if (network.customSite == null) network.customSite = "";
        if (network.customSite.length() > 200) network.customSite = "";
        if (network.server == null || !network.server.matches("https?://[^\\s]+")) network.server = new Network().server;
        if (cleaner.schedule == null) cleaner.schedule = new Cleaner().schedule;
        cleaner.minAgeHours = Math.max(1, Math.min(24 * 30, cleaner.minAgeHours));
        normalize(cleaner.schedule);
        if (sorter.schedule == null) sorter.schedule = new Schedule();
        if (sorter.nameRules == null) sorter.nameRules = new java.util.ArrayList<>();
        if (sorter.grouping == null) sorter.grouping = sorter.groupByMonth ? "MONTH" : "NONE";
        if (!java.util.List.of("NONE", "MONTH", "SITE").contains(sorter.grouping)) sorter.grouping = "NONE";
        normalize(sorter.schedule);
        if (!(ui.scale >= 1.0 && ui.scale <= 2.0)) ui.scale = 1.0;
        ui.statusBarRefreshSec = Math.max(2, Math.min(10, ui.statusBarRefreshSec));
        return this;
    }

    /** A settings file edited by hand may hold any text: a wrong time or day goes back to the default. */
    private static void normalize(Schedule s) {
        if (s.time == null || !s.time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) s.time = "18:00";
        if (s.day != null) {
            try {
                java.time.DayOfWeek.valueOf(s.day);
            } catch (IllegalArgumentException e) {
                s.day = null;
            }
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
