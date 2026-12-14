package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import com.winx.core.L;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Programs that start after signing in on Linux: .desktop files in ~/.config/autostart and /etc/xdg/autostart.
 * One is switched off by the standard line {@code Hidden=true}. A file of the whole system is never changed:
 * the user's own file with the same name wins over it, so no administrator rights are needed.
 */
public final class LinuxAutostart {

    /** The desktop does not work properly without these, so they are not offered. */
    private static final Pattern NEEDED = Pattern.compile("(?i).*(polkit|keyring|kwallet|at-spi|settings-daemon|gsd-|xdg-user-dirs|xdg-desktop-portal|ibus|fcitx"
            + "|im-launch|nm-applet|blueman|pulseaudio|pipewire|wireplumber|screensaver|light-locker|xfce4-power-manager|plasmashell|snap-userd).*");
    private static final String GNOME_KEY = "X-GNOME-Autostart-enabled";
    private static final String MATE_KEY = "X-MATE-Autostart-enabled";

    /** @param file name of its file, e.g. "telegram.desktop" */
    public record Entry(String file, String name, String about, String command, boolean enabled) {

        /** Key in {@link UndoStore}. */
        public String undoKey() {
            return "autostart:" + file;
        }
    }

    /** @param system names of the parts of the desktop itself, which are left alone */
    public record Found(List<Entry> entries, List<String> system) {}

    private final Path own;
    private final List<Path> shared;
    private final List<String> desktops;

    /** @param desktops what XDG_CURRENT_DESKTOP says, e.g. "ubuntu:GNOME" */
    public LinuxAutostart(Path own, List<Path> shared, String desktops) {
        this.own = own;
        this.shared = shared;
        this.desktops = Arrays.stream((desktops == null ? "" : desktops).split(":")).filter(s -> !s.isBlank()).toList();
    }

    /** The folders of this user. */
    public static LinuxAutostart current() {
        String config = System.getenv("XDG_CONFIG_HOME");
        Path home = config != null && config.startsWith("/") ? Path.of(config) : Path.of(System.getProperty("user.home"), ".config");
        String dirs = System.getenv("XDG_CONFIG_DIRS");
        List<Path> shared = Arrays.stream((dirs == null || dirs.isBlank() ? "/etc/xdg" : dirs).split(":"))
                .filter(d -> d.startsWith("/")).map(d -> Path.of(d, "autostart")).toList();
        return new LinuxAutostart(home.resolve("autostart"), shared, System.getenv("XDG_CURRENT_DESKTOP"));
    }

    /** Everything that would start in this desktop, switched off entries included. */
    public Found list() {
        Map<String, Path> common = new TreeMap<>();
        for (Path dir : shared) files(dir).forEach(p -> common.putIfAbsent(p.getFileName().toString(), p));
        Map<String, Path> all = new TreeMap<>(common);
        files(own).forEach(p -> all.put(p.getFileName().toString(), p));

        List<Entry> entries = new ArrayList<>();
        List<String> system = new ArrayList<>();
        all.forEach((file, path) -> {
            Map<String, String> k = read(path);
            Path base = common.get(file);
            Map<String, String> b = base == null ? Map.of() : base.equals(path) ? k : read(base);
            if (k == null || b == null) return;
            String command = k.getOrDefault("Exec", b.getOrDefault("Exec", ""));
            if (command.isBlank() || !forThisDesktop(k) || !installed(k)) return;
            String name = text(k, "Name", text(b, "Name", file.replaceFirst("\\.desktop$", "")));
            if (base != null && partOfSystem(file, b)) {
                if (!system.contains(name)) system.add(name);
            } else {
                entries.add(new Entry(file, name, text(k, "Comment", text(b, "Comment", "")), command, enabled(k)));
            }
        });
        entries.sort((x, y) -> x.name().compareToIgnoreCase(y.name()));
        return new Found(entries, system);
    }

    private static Stream<Path> files(Path dir) {
        File[] f = dir.toFile().listFiles((d, n) -> n.endsWith(".desktop"));
        return f == null ? Stream.empty() : Arrays.stream(f).filter(File::isFile).map(File::toPath);
    }

    /** The lines of [Desktop Entry]; null when the file cannot be read. */
    private static Map<String, String> read(Path p) {
        try {
            Map<String, String> m = new HashMap<>();
            boolean inside = false;
            for (String line : Files.readString(p).lines().toList()) {
                if (line.startsWith("[")) inside = line.strip().equals("[Desktop Entry]");
                int eq = line.indexOf('=');
                if (inside && eq > 0 && !line.startsWith("#")) m.putIfAbsent(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
            }
            return m;
        } catch (IOException e) {
            AppLog.warn("Autostart file not read: " + p + ": " + e);
            return null;
        }
    }

    private static String text(Map<String, String> k, String key, String otherwise) {
        String t = k.get(key + "[" + L.language() + "]");
        if (t == null || t.isBlank()) t = k.get(key);
        return t == null || t.isBlank() ? otherwise : t.replace("\\s", " ").replace("\\n", " ");
    }

    private static boolean partOfSystem(String file, Map<String, String> k) {
        return yes(k.get("NoDisplay")) || k.containsKey("X-GNOME-Autostart-Phase") || k.containsKey("X-KDE-autostart-phase")
                || NEEDED.matcher(file).matches();
    }

    private boolean forThisDesktop(Map<String, String> k) {
        if (desktops.isEmpty()) return true;
        String only = k.get("OnlyShowIn");
        if (only != null && !only.isBlank() && Arrays.stream(only.split(";")).noneMatch(this::here)) return false;
        String not = k.get("NotShowIn");
        return not == null || Arrays.stream(not.split(";")).noneMatch(this::here);
    }

    private boolean here(String desktop) {
        return desktops.stream().anyMatch(d -> d.equalsIgnoreCase(desktop.strip()));
    }

    /** TryExec names a program without which the entry does nothing. */
    private static boolean installed(Map<String, String> k) {
        String p = k.get("TryExec");
        if (p == null || p.isBlank()) return true;
        if (p.startsWith("/")) return Files.exists(Path.of(p));
        return Arrays.stream(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)).anyMatch(d -> !d.isBlank() && new File(d, p).exists());
    }

    private boolean enabled(Map<String, String> k) {
        if (yes(k.get("Hidden"))) return false;
        boolean gnome = here("GNOME") || here("Unity") || here("X-Cinnamon") || here("Budgie");
        return !(gnome && no(k.get(GNOME_KEY)) || here("MATE") && no(k.get(MATE_KEY)));
    }

    private static boolean yes(String v) {
        return "true".equalsIgnoreCase(v);
    }

    private static boolean no(String v) {
        return "false".equalsIgnoreCase(v);
    }

    /** Switches entries on or off and returns the ones that did not change. */
    public List<Entry> set(UndoStore undo, Map<Entry, Boolean> wanted) {
        wanted.forEach((e, on) -> {
            undo.before(e.undoKey(), String.valueOf(e.enabled()));
            try {
                write(e.file(), on);
            } catch (IOException ex) {
                AppLog.warn("Autostart file not written: " + e.file() + ": " + ex);
            }
        });
        Map<String, Boolean> now = new HashMap<>();
        for (Entry e : list().entries()) now.put(e.file(), e.enabled());
        List<Entry> failed = new ArrayList<>();
        wanted.forEach((e, on) -> {
            undo.after(e.undoKey(), String.valueOf(now.getOrDefault(e.file(), e.enabled())));
            if (!on.equals(now.get(e.file()))) failed.add(e);
        });
        return failed;
    }

    private void write(String file, boolean on) throws IOException {
        Path mine = own.resolve(file);
        Path base = shared.stream().map(d -> d.resolve(file)).filter(Files::isRegularFile).findFirst().orElse(null);
        String text = switched(Files.readString(Files.exists(mine) || base == null ? mine : base), on);
        if (base != null && text.equals(Files.readString(base))) {
            Files.deleteIfExists(mine); // nothing differs from the file of the system any more
            return;
        }
        Files.createDirectories(own);
        Path tmp = own.resolve(file + ".tmp");
        Files.writeString(tmp, text);
        Files.move(tmp, mine, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); // a link is replaced, not what it leads to
    }

    /** The same file with the entry on or off; nothing else in it changes. */
    static String switched(String text, boolean on) {
        StringBuilder out = new StringBuilder();
        boolean inside = false;
        for (String line : text.split("(?<=\n)")) {
            String s = line.strip();
            if (s.startsWith("[")) {
                inside = s.equals("[Desktop Entry]");
                out.append(line);
                if (inside && !on) out.append(line.endsWith("\n") ? "" : "\n").append("Hidden=true\n");
                continue;
            }
            int eq = s.indexOf('=');
            String key = eq < 0 ? "" : s.substring(0, eq).strip();
            if (inside && key.equals("Hidden")) continue;
            if (inside && on && (key.equals(GNOME_KEY) || key.equals(MATE_KEY)) && no(s.substring(eq + 1).strip())) continue;
            out.append(line);
        }
        return out.toString();
    }
}
