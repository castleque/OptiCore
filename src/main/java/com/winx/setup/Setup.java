package com.winx.setup;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.Settings;
import com.winx.core.SettingsStore;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Installs and removes OptiCore on Windows, without the Windows Installer.
 *
 * <p>setup.exe unpacks the program into a temporary folder and starts it with {@link #SETUP_FLAG}. That copy
 * shows the wizard and copies its own folder to the chosen one, makes the shortcuts, adds the program to
 * "Installed apps" and saves the chosen language and theme. Removal is the installed copy started with
 * {@link #UNINSTALL_FLAG}: it deletes only what setup put there, the data of the user stays.
 */
public final class Setup {

    /** setup.exe passes this one: never change what it means. */
    public static final String SETUP_FLAG = "--setup";
    /** Written to "Installed apps": never change what it means. */
    public static final String UNINSTALL_FLAG = "--uninstall";
    /** No window: for tests and for administrators. */
    public static final String QUIET_FLAG = "--quiet";
    public static final String DIR_FLAG = "--dir=";
    public static final String LANG_FLAG = "--lang=";
    public static final String THEME_FLAG = "--theme=";

    static final String KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\OptiCore";
    private static final String MENU_FOLDER = "OptiCore";

    /** What the user chose in the wizard. */
    public record Choice(String lang, boolean light, Path folder, boolean desktop, boolean startMenu, boolean withWindows) {}

    /** A step of the work, for the lines under the progress bar. */
    public enum Step { OLD, COPY, SHORTCUTS, APPS, SETTINGS }

    public interface Progress {
        void at(Step step, double fraction);
    }

    /** A reason to show to the user; the text is in the language of the wizard. */
    public static final class Problem extends IOException {
        public final Kind kind;

        public enum Kind { EMPTY, RELATIVE, LETTERS, NOT_EMPTY, NO_ACCESS, RUNNING, COPY }

        Problem(Kind kind, String detail) {
            super(kind + (detail == null ? "" : ": " + detail));
            this.kind = kind;
        }
    }

    private Setup() {}

    private interface CommandLine extends com.sun.jna.Library {
        CommandLine KERNEL = com.sun.jna.Native.load("kernel32", CommandLine.class);

        com.sun.jna.WString GetCommandLineW();
    }

    /**
     * The arguments as Windows has them. Java gets them in the old code page of the system, where Cyrillic
     * (and the letters ң, ө, ү of Kyrgyz) can turn into "?": a folder in --dir= would be lost.
     */
    public static List<String> arguments(List<String> java) {
        if (com.winx.core.Os.LINUX) return java;
        try {
            com.sun.jna.ptr.IntByReference n = new com.sun.jna.ptr.IntByReference();
            com.sun.jna.Pointer argv = com.sun.jna.platform.win32.Shell32.INSTANCE.CommandLineToArgvW(CommandLine.KERNEL.GetCommandLineW(), n);
            if (argv == null) return java;
            try {
                List<String> all = new ArrayList<>();
                for (com.sun.jna.Pointer a : argv.getPointerArray(0, n.getValue())) all.add(a.getWideString(0));
                // the first is the program itself; the launcher may add nothing else, so the last ones are ours
                int skip = all.size() - java.size();
                return skip >= 1 ? List.copyOf(all.subList(skip, all.size())) : java;
            } finally {
                com.sun.jna.platform.win32.Kernel32.INSTANCE.LocalFree(argv);
            }
        } catch (RuntimeException | LinkageError e) {
            return java;
        }
    }

    // ---- where the program is ----

    /** The folder of the running program, or empty when it was started from the source code (the demo). */
    public static Optional<Path> home() {
        String p = System.getProperty("jpackage.app-path");
        if (p == null || p.isBlank()) return Optional.empty();
        Path h = Path.of(p).toAbsolutePath().normalize().getParent();
        return isProgram(h) ? Optional.of(h) : Optional.empty();
    }

    static boolean isProgram(Path dir) {
        return dir != null && Files.isRegularFile(dir.resolve("OptiCore.exe")) && Files.isDirectory(dir.resolve("app")) && Files.isDirectory(dir.resolve("runtime"));
    }

    /** Where it goes when the user changes nothing: the folder of the user, no administrator needed. */
    public static Path defaultFolder() {
        String local = System.getenv("LOCALAPPDATA");
        Path p = Path.of(local == null ? System.getProperty("user.home") : local, "Programs", "OptiCore");
        // a user name in letters Java cannot start from: a folder on the disk itself
        return javaCanStartFrom(p) ? p : Path.of(p.getRoot() == null ? "C:\\" : p.getRoot().toString(), "OptiCore");
    }

    /**
     * Java finds its own files through the old code page of Windows. From a folder with other letters (Kyrgyz ң, ө, ү
     * on a Russian Windows, Cyrillic on an English one) the installed program would not start at all.
     */
    static boolean javaCanStartFrom(Path folder) {
        String cp = System.getProperty("sun.jnu.encoding");
        try {
            return cp == null || java.nio.charset.Charset.forName(cp).newEncoder().canEncode(folder.toString());
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Where it was installed before, so a new version goes to the same place. */
    public static Optional<Path> installedFolder() {
        try {
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, KEY)) return Optional.empty();
            Path p = Path.of(Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, KEY, "InstallLocation"));
            return isProgram(p) ? Optional.of(p) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    // ---- the folder ----

    /**
     * Checks the chosen folder before anything is changed. A folder with other files is refused:
     * removal deletes the program folder, and someone's documents must never be in it.
     */
    public static void checkFolder(Path folder) throws Problem {
        if (folder == null || folder.toString().isBlank()) throw new Problem(Problem.Kind.EMPTY, null);
        if (!folder.isAbsolute() || folder.getRoot() == null) throw new Problem(Problem.Kind.RELATIVE, folder.toString());
        if (!javaCanStartFrom(folder)) throw new Problem(Problem.Kind.LETTERS, folder.toString());
        if (Files.isDirectory(folder) && !isProgram(folder) && !isEmpty(folder)) throw new Problem(Problem.Kind.NOT_EMPTY, folder.toString());
        Path probe = null;
        try {
            Files.createDirectories(folder);
            probe = Files.createTempFile(folder, ".opticore", ".tmp");
        } catch (IOException | SecurityException e) {
            throw new Problem(Problem.Kind.NO_ACCESS, folder.toString());
        } finally {
            if (probe != null) try {
                Files.deleteIfExists(probe);
            } catch (IOException ignored) {
                // a temporary file of a few bytes
            }
        }
    }

    private static boolean isEmpty(Path dir) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.findAny().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    /** Free space on the disk of the folder, in bytes; -1 when unknown. */
    public static long freeSpace(Path folder) {
        for (Path p = folder; p != null; p = p.getParent()) {
            if (Files.exists(p)) return p.toFile().getUsableSpace();
        }
        return -1;
    }

    /** Size of the program folder, in bytes. */
    public static long size(Path home) {
        try (Stream<Path> s = Files.walk(home)) {
            return s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        } catch (IOException e) {
            return 0;
        }
    }

    // ---- running copies ----

    /** True while OptiCore is open: its files cannot be replaced then. */
    public static boolean running(AppPaths paths) {
        if (!Files.exists(paths.lockFile())) return false;
        try (FileChannel c = FileChannel.open(paths.lockFile(), StandardOpenOption.WRITE)) {
            FileLock l = c.tryLock();
            if (l == null) return true;
            l.release();
            return false;
        } catch (IOException e) {
            return true; // held by the running program
        }
    }

    // ---- installing ----

    /** Everything, in order. Stops at the first problem; what was copied stays and is replaced by the next try. */
    public static void install(Path from, Choice c, AppPaths data, Progress progress) throws IOException, InterruptedException {
        checkFolder(c.folder());
        if (running(data)) throw new Problem(Problem.Kind.RUNNING, null);
        progress.at(Step.OLD, 0);
        removeOldInstaller();
        progress.at(Step.COPY, 0);
        copyProgram(from, c.folder(), f -> progress.at(Step.COPY, f));
        progress.at(Step.SHORTCUTS, 0);
        Path exe = c.folder().resolve("OptiCore.exe");
        List<String[]> links = new ArrayList<>();
        if (c.startMenu()) {
            links.add(new String[]{"Programs", MENU_FOLDER + "\\OptiCore.lnk", ""});
            links.add(new String[]{"Programs", MENU_FOLDER + "\\" + removeName(c.lang()) + ".lnk", UNINSTALL_FLAG});
        }
        if (c.desktop()) links.add(new String[]{"Desktop", "OptiCore.lnk", ""});
        shortcuts(links, exe);
        progress.at(Step.APPS, 0);
        register(c.folder(), size(c.folder()));
        progress.at(Step.SETTINGS, 0);
        saveSettings(data.settingsFile(), c);
        progress.at(Step.SETTINGS, 1);
    }

    /** Puts the program files of {@code from} in {@code to}; the files of the older version there go first. */
    static void copyProgram(Path from, Path to, java.util.function.DoubleConsumer progress) throws IOException {
        if (from.toAbsolutePath().normalize().equals(to.toAbsolutePath().normalize())) {
            progress.accept(1);
            return;
        }
        Files.createDirectories(to);
        for (Path name : programNames(to)) deleteTree(to.resolve(name));
        long total = Math.max(1, size(from));
        long[] done = {0};
        List<Path> all;
        try (Stream<Path> s = Files.walk(from)) {
            all = s.toList();
        }
        for (Path p : all) {
            Path target = to.resolve(from.relativize(p).toString());
            if (Files.isDirectory(p)) {
                Files.createDirectories(target);
                continue;
            }
            try {
                Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            } catch (IOException e) {
                throw new Problem(Problem.Kind.COPY, e.toString());
            }
            done[0] += p.toFile().length();
            progress.accept(Math.min(1, done[0] / (double) total));
        }
        progress.accept(1);
    }

    /** What belongs to the program in its folder; the rest (if someone put files there later) is not touched. */
    static List<Path> programNames(Path dir) throws IOException {
        List<Path> names = new ArrayList<>();
        if (!Files.isDirectory(dir)) return names;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (n.equals("app") || n.equals("runtime") || n.equals(".update") || n.startsWith("OptiCore") || n.equals(".jpackage.xml")) names.add(p.getFileName());
            }
        }
        return names;
    }

    /** Language and theme for the first start; an earlier user keeps the rest of the settings. */
    static void saveSettings(Path file, Choice c) throws IOException {
        boolean fresh = !Files.exists(file);
        Files.createDirectories(file.getParent()); // a new computer has no data folder yet
        SettingsStore store = new SettingsStore(file);
        Settings s = store.load();
        s.ui.language = c.lang();
        s.ui.lightTheme = c.light();
        s.autostart = c.withWindows();
        // folders made by sorting keep the names they already have
        if (fresh) s.sorter.folderLanguage = c.lang();
        store.save(s);
    }

    /** The choices of an earlier installation, to start the wizard with. */
    public static Optional<Settings> earlierSettings(Path file) {
        if (!Files.exists(file)) return Optional.empty();
        return Optional.of(new SettingsStore(file).load());
    }

    /** The name of the shortcut that removes the program, in the language of the user. */
    static String removeName(String lang) {
        return switch (lang) {
            case "ru" -> "Удалить OptiCore";
            case "ky" -> "OptiCore өчүрүү";
            default -> "Uninstall OptiCore";
        };
    }

    // ---- Windows: shortcuts, Installed apps, the old installer ----

    /**
     * Shortcuts in folders of the shell ("Desktop", "Programs"). Made with IShellLinkW: WScript.Shell knows only the
     * letters of the old code page and fails on a folder like "Мои программы" or a name with ң, ө, ү.
     */
    private static void shortcuts(List<String[]> links, Path exe) throws IOException, InterruptedException {
        if (links.isEmpty()) return;
        List<String> env = new ArrayList<>(List.of("OC_EXE", exe.toString(), "OC_N", String.valueOf(links.size())));
        for (int i = 0; i < links.size(); i++) {
            env.addAll(List.of("OC_WHERE" + i, links.get(i)[0], "OC_NAME" + i, links.get(i)[1], "OC_ARGS" + i, links.get(i)[2]));
        }
        String script = SHELL_LINK
                + "for($i=0;$i -lt [int]$env:OC_N;$i++){"
                + "$f=Join-Path ([Environment]::GetFolderPath((Get-Item \"env:OC_WHERE$i\").Value)) (Get-Item \"env:OC_NAME$i\").Value;"
                + "New-Item -ItemType Directory -Force (Split-Path $f) | Out-Null;"
                + "$a=(Get-Item \"env:OC_ARGS$i\" -ErrorAction SilentlyContinue).Value; if($null -eq $a){$a=''};"
                + "[OcLink]::Make($f,$env:OC_EXE,$a,(Split-Path $env:OC_EXE))}";
        powershell(script, env.toArray(String[]::new));
    }

    /** A small C# class for PowerShell: the Unicode shortcut interface of Windows. */
    private static final String SHELL_LINK = """
            Add-Type -TypeDefinition @'
            using System; using System.Text; using System.Runtime.InteropServices; using System.Runtime.InteropServices.ComTypes;
            [ComImport, Guid("00021401-0000-0000-C000-000000000046")] class CShellLink {}
            [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("000214F9-0000-0000-C000-000000000046")]
            interface IShellLinkW {
              void GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder f, int c, IntPtr fd, int fl);
              void GetIDList(out IntPtr p); void SetIDList(IntPtr p);
              void GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder n, int c);
              void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string n);
              void GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder d, int c);
              void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string d);
              void GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder a, int c);
              void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string a);
              void GetHotkey(out short h); void SetHotkey(short h);
              void GetShowCmd(out int s); void SetShowCmd(int s);
              void GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder p, int c, out int i);
              void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string p, int i);
              void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string p, int r);
              void Resolve(IntPtr h, int f);
              void SetPath([MarshalAs(UnmanagedType.LPWStr)] string f);
            }
            public static class OcLink {
              public static void Make(string lnk, string exe, string args, string dir) {
                var l = (IShellLinkW) new CShellLink();
                l.SetPath(exe); l.SetArguments(args); l.SetWorkingDirectory(dir); l.SetIconLocation(exe, 0); l.SetDescription("OptiCore");
                ((IPersistFile) l).Save(lnk, true);
              }
            }
            '@
            """;

    private static void removeShortcuts() {
        String script = "$d=[Environment]::GetFolderPath('Desktop');$m=[Environment]::GetFolderPath('Programs');"
                + "Remove-Item -LiteralPath (Join-Path $d 'OptiCore.lnk') -Force -ErrorAction SilentlyContinue;"
                + "Remove-Item -LiteralPath (Join-Path $m '" + MENU_FOLDER + "') -Recurse -Force -ErrorAction SilentlyContinue";
        try {
            powershell(script);
        } catch (IOException | InterruptedException e) {
            AppLog.warn("Shortcuts stay: " + e);
        }
    }

    /** The entry in "Installed apps", with the button to remove the program. */
    static void register(Path folder, long bytes) {
        String exe = folder.resolve("OptiCore.exe").toString();
        WinReg.HKEY u = WinReg.HKEY_CURRENT_USER;
        Advapi32Util.registryCreateKey(u, KEY);
        Advapi32Util.registrySetStringValue(u, KEY, "DisplayName", "OptiCore");
        Advapi32Util.registrySetStringValue(u, KEY, "DisplayVersion", com.winx.ui.News.version());
        Advapi32Util.registrySetStringValue(u, KEY, "Publisher", "OptiCore");
        Advapi32Util.registrySetStringValue(u, KEY, "DisplayIcon", exe + ",0");
        Advapi32Util.registrySetStringValue(u, KEY, "InstallLocation", folder.toString());
        Advapi32Util.registrySetStringValue(u, KEY, "UninstallString", "\"" + exe + "\" " + UNINSTALL_FLAG);
        Advapi32Util.registrySetStringValue(u, KEY, "QuietUninstallString", "\"" + exe + "\" " + UNINSTALL_FLAG + " " + QUIET_FLAG);
        Advapi32Util.registrySetStringValue(u, KEY, "URLInfoAbout", "https://github.com/castleque/OptiCore");
        Advapi32Util.registrySetIntValue(u, KEY, "EstimatedSize", (int) Math.min(Integer.MAX_VALUE, bytes / 1024));
        Advapi32Util.registrySetIntValue(u, KEY, "NoModify", 1);
        Advapi32Util.registrySetIntValue(u, KEY, "NoRepair", 1);
    }

    /** After an update by the program itself, "Installed apps" shows the new number too. */
    public static void refreshEntry() {
        try {
            Optional<Path> home = home();
            if (home.isEmpty() || !Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, KEY)) return;
            String at = Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, KEY, "InstallLocation");
            if (!Path.of(at).toAbsolutePath().normalize().equals(home.get())) return;
            String v = com.winx.ui.News.version();
            if (!v.equals(Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, KEY, "DisplayVersion"))) {
                Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, KEY, "DisplayVersion", v);
            }
        } catch (RuntimeException e) {
            AppLog.warn("Installed apps entry: " + e);
        }
    }

    /** True when a version from the earlier installer (Windows Installer) is on this computer. */
    public static boolean oldInstallerPresent() {
        return !oldProductCodes().isEmpty();
    }

    /** Versions up to 13.5 came with the Windows Installer: remove that one quietly, the new copy takes its place. */
    private static void removeOldInstaller() throws IOException, InterruptedException {
        for (String code : oldProductCodes()) {
            Process p = new ProcessBuilder("msiexec.exe", "/x", code, "/qn", "/norestart")
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!p.waitFor(3, TimeUnit.MINUTES)) p.destroy();
            AppLog.info("Earlier installer removed " + code + ": " + p.exitValue());
        }
    }

    private static List<String> oldProductCodes() {
        String script = "$i=New-Object -ComObject WindowsInstaller.Installer;"
                + "@($i.ProductsEx('','',7))|Where-Object{$_.InstallProperty('ProductName') -eq 'OptiCore'}|"
                + "ForEach-Object{$_.GetType().InvokeMember('ProductCode',[Reflection.BindingFlags]::GetProperty,$null,$_,$null)}";
        try {
            return powershell(script).lines().map(String::trim).filter(l -> l.matches("\\{[0-9A-Fa-f-]{36}}")).toList();
        } catch (IOException | InterruptedException e) {
            AppLog.warn("Earlier installer not checked: " + e);
            return List.of();
        }
    }

    private static String powershell(String script, String... env) throws IOException, InterruptedException {
        // as UTF-16 in base64: the script survives quoting and its line breaks
        String encoded = java.util.Base64.getEncoder().encodeToString(("[Console]::OutputEncoding=[Text.Encoding]::UTF8;$ErrorActionPreference='Stop'\n" + script).getBytes(StandardCharsets.UTF_16LE));
        ProcessBuilder b = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded).redirectErrorStream(true);
        for (int i = 0; i + 1 < env.length; i += 2) b.environment().put(env[i], env[i + 1]);
        Process p = b.start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(2, TimeUnit.MINUTES)) {
            p.destroy();
            throw new IOException("powershell did not finish");
        }
        if (p.exitValue() != 0) throw new IOException("powershell: " + out.strip());
        return out;
    }

    // ---- removing ----

    /**
     * Everything but the files themselves: shortcuts, autostart, scheduled tasks, the entry in "Installed apps".
     * The files go after the program closes, see {@link #deleteAfterExit}. The settings, history and «Сейф» stay.
     */
    public static void uninstall() {
        removeShortcuts();
        try {
            Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Run", "OptiCore");
        } catch (RuntimeException ignored) {
            // autostart was off
        }
        com.winx.core.TaskScheduler.remove(com.winx.tools.sorter.logic.SortSchedule.TASK_NAME);
        com.winx.core.TaskScheduler.remove(com.winx.tools.cleaner.AutoClean.TASK_NAME);
        try {
            if (Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, KEY)) Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, KEY);
        } catch (RuntimeException e) {
            AppLog.warn("Installed apps entry stays: " + e);
        }
    }

    /** A running program cannot delete itself: a hidden helper waits for it to close and deletes the program files. */
    public static void deleteAfterExit(Path folder) {
        String script = "$d=$env:OC_DIR;$names='app','runtime','.update','.jpackage.xml';"
                + "for($t=0;$t -lt 30;$t++){Start-Sleep 1;"
                + "foreach($n in $names){Remove-Item -LiteralPath (Join-Path $d $n) -Recurse -Force -ErrorAction SilentlyContinue};"
                + "Get-ChildItem -LiteralPath $d -Filter 'OptiCore*' -Force -ErrorAction SilentlyContinue|Remove-Item -Recurse -Force -ErrorAction SilentlyContinue;"
                + "if(-not (Test-Path -LiteralPath (Join-Path $d 'OptiCore.exe'))){break}};"
                + "if(-not (Get-ChildItem -LiteralPath $d -Force -ErrorAction SilentlyContinue)){Remove-Item -LiteralPath $d -Force -ErrorAction SilentlyContinue}";
        ProcessBuilder b = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-Command", script)
                .directory(folder.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        b.environment().put("OC_DIR", folder.toString());
        try {
            b.start();
        } catch (IOException e) {
            AppLog.error("The program files stay", e);
        }
    }

    /** Starts the installed program after the wizard. */
    public static void start(Path folder) {
        ProcessBuilder b = new ProcessBuilder(folder.resolve("OptiCore.exe").toString()).directory(folder.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        // left by the launcher of the wizard; the installed copy must not take them for its own
        b.environment().keySet().removeIf(k -> k.startsWith("_JPACKAGE"));
        try {
            b.start();
        } catch (IOException e) {
            AppLog.error("Cannot start OptiCore", e);
        }
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(dir);
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                if (Files.getFileStore(f).supportsFileAttributeView("dos") && Boolean.TRUE.equals(Files.getAttribute(f, "dos:readonly", LinkOption.NOFOLLOW_LINKS))) {
                    Files.setAttribute(f, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
                }
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
