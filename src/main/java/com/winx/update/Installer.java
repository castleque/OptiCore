package com.winx.update;

import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.CancellationToken;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.Privileges;
import com.winx.core.ProgressListener;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.winx.core.L.tr;

/**
 * Puts a new version in the place of the running one.
 *
 * <p>A running program cannot replace its own files, so the work is split. While OptiCore is open the
 * new version is downloaded, checked and unpacked twice into {@code .update} inside the program folder.
 * Then OptiCore closes, and the second copy (the helper) swaps the folders by renaming them, which takes
 * a moment and can be undone, and starts the program again. A .deb is installed by the system instead.
 */
public final class Installer {

    /** The helper is the NEW version started by the OLD one: never change what this argument means. */
    public static final String FINISH_FLAG = "--finish-update=";
    public static final String DONE_FLAG = "--updated";
    public static final String FAILED_FLAG = "--update-failed";
    /** The screen that tells how it went. */
    public static final String SCREEN = "update";

    private static final String WORK = ".update";
    private static final long STALLED_MS = 45_000;
    private static final long CLOSE_WAIT_SEC = 60;
    private static final long LOCKED_WAIT_MS = 40_000;

    public enum Kind {
        /** A folder that came from the archive. */
        FOLDER,
        /** Installed from the .deb. */
        DEB,
        /** Started from the source code: there is nothing to replace. */
        SOURCE
    }

    /** The folder of the program belongs to the administrator. */
    public static final class NoAccessException extends IOException {}

    /** A reason to show to the user as it is. */
    public static final class ProblemException extends IOException {
        ProblemException(String text) {
            super(text);
        }
    }

    private final Path exe;
    private final Path home;

    /** An update is being downloaded or put in place: its files must not be cleaned away meanwhile. */
    private static volatile boolean working;

    public Installer() {
        this(System.getProperty("jpackage.app-path"));
    }

    Installer(String appPath) {
        Path e = appPath == null || appPath.isBlank() ? null : Path.of(appPath).toAbsolutePath().normalize();
        Path h = e == null ? null : homeOf(e);
        exe = h == null ? null : e;
        home = h;
    }

    /** OptiCore.exe lies in the folder itself, on Linux the program is in "bin". Null when it is not our folder. */
    private static Path homeOf(Path exe) {
        Path h = Os.LINUX ? exe.getParent().getParent() : exe.getParent();
        return h != null && Files.isDirectory(h.resolve(Os.pick("app", "lib/app"))) && Files.isDirectory(h.resolve(Os.pick("runtime", "lib/runtime"))) ? h : null;
    }

    /** Where the program lies, for the user. */
    public static String folder() {
        return String.valueOf(new Installer().home);
    }

    /** The folder of the running program; null when started from the source code. */
    public static Path programFolder() {
        return new Installer().home;
    }

    /** True from the start of a download until the program closes for the new version, or the update fails. */
    public static boolean working() {
        return working;
    }

    public Kind kind() {
        if (home == null) return Kind.SOURCE;
        return Os.LINUX && home.equals(Path.of("/opt/opticore")) && Files.exists(Path.of("/var/lib/dpkg/info/opticore.list")) ? Kind.DEB : Kind.FOLDER;
    }

    /** The file of a release for this computer; null when the release has none. */
    public Release.Asset fileOf(Release r) {
        return r.asset(kind() == Kind.DEB ? "-linux-x64.deb" : Os.pick("-windows-x64.zip", "-linux-x64.tar.gz"));
    }

    /**
     * Downloads and gets everything ready; the program goes on working meanwhile.
     *
     * @param noReturn called when the rest can no longer be stopped
     * @return what to do last: closes nothing itself, the caller exits after it
     */
    public NextStart prepare(Release r, Path dataDir, ProgressListener progress, CancellationToken token, Runnable noReturn) throws IOException, InterruptedException {
        Release.Asset file = fileOf(r);
        if (file == null || home == null) throw new ProblemException(tr("В этой версии нет файла для вашего компьютера."));
        working = true;
        try {
            return kind() == Kind.DEB ? installDeb(file, dataDir.resolve("update"), progress, token, noReturn) : prepareFolder(file, progress, token);
        } catch (IOException | InterruptedException | RuntimeException e) {
            working = false;
            throw e;
        }
    }

    /** Starts what comes after the running copy. False when it could not be started. */
    @FunctionalInterface
    public interface NextStart {
        boolean go();
    }

    private NextStart prepareFolder(Release.Asset file, ProgressListener progress, CancellationToken token) throws IOException, InterruptedException {
        Path work = home.resolve(WORK);
        try {
            deleteTree(work);
            Files.createDirectory(work);
            Files.delete(Files.createFile(home.resolve(WORK + "-check")));
        } catch (AccessDeniedException e) {
            throw new NoAccessException();
        }
        try {
            long need = file.size() * 5; // the archive and two unpacked copies
            if (Files.getFileStore(work).getUsableSpace() < need) throw new ProblemException(tr("Не хватает места на диске: нужно {0}.", Format.bytes(need)));
            Path archive = work.resolve("archive");
            download(file, archive, progress, token);

            progress.progress(0.92, tr("распаковка"));
            Path unpacked = Files.createDirectory(work.resolve("unpacked"));
            if (Os.LINUX) untar(archive, unpacked);
            else unzip(archive, unpacked, token);
            Files.delete(archive);
            Path ready = unpacked.resolve("OptiCore");
            Path readyExe = ready.resolve(home.relativize(exe));
            // the folder may have been given another name, the program inside it not
            if (!Files.isRegularFile(readyExe) || homeOf(readyExe) == null) throw new ProblemException(tr("В архиве новой версии не хватает файлов."));
            token.throwIfCancelled();

            progress.progress(0.97, tr("подготовка"));
            Path helper = work.resolve("helper");
            copyTree(ready, helper);
            token.throwIfCancelled();
            progress.progress(1, "");
            return () -> start(helper.resolve(home.relativize(exe)), home, FINISH_FLAG + ProcessHandle.current().pid());
        } catch (IOException | RuntimeException e) {
            cleanUp(work, 5_000);
            throw e;
        }
    }

    private NextStart installDeb(Release.Asset file, Path dir, ProgressListener progress, CancellationToken token, Runnable noReturn) throws IOException, InterruptedException {
        deleteTree(dir);
        Files.createDirectories(dir);
        try {
            Path deb = dir.resolve("opticore.deb");
            download(file, deb, progress, token);
            token.throwIfCancelled();
            noReturn.run();
            progress.progress(0.95, tr("установка: система попросит пароль"));
            Process p;
            try {
                p = Os.command("pkexec", "apt-get", "install", "-y", "--allow-downgrades", deb.toString()).redirectErrorStream(true).start();
            } catch (IOException e) {
                throw new ProblemException(tr("Нет программы pkexec, без неё пароль не спросить. Установите новый файл .deb вручную."));
            }
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int code = p.waitFor();
            if (code == 126 || code == 127) throw new ProblemException(tr("Установка отменена: пароль не введён."));
            if (code != 0) {
                AppLog.warn("apt-get " + code + ": " + out);
                throw new ProblemException(tr("Система не установила новую версию. Подробности в журнале программы (Настройки → Данные)."));
            }
        } finally {
            deleteTree(dir);
        }
        return () -> start(exe, home, Privileges.RELAUNCH_FLAG, DONE_FLAG, "--open=" + SCREEN);
    }

    // ---- download ----

    /** Writes the file and compares its size and checksum with what GitHub says. Takes 90% of the progress. */
    static void download(Release.Asset file, Path to, ProgressListener progress, CancellationToken token) throws IOException, InterruptedException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        long done = 0;
        try (HttpClient client = Updater.client()) {
            HttpRequest q = HttpRequest.newBuilder(URI.create(file.url())).timeout(Duration.ofSeconds(30)).header("User-Agent", "OptiCore").build();
            HttpResponse<InputStream> a = client.send(q, HttpResponse.BodyHandlers.ofInputStream());
            InputStream in = a.body();
            AtomicLong heard = new AtomicLong(System.currentTimeMillis());
            // a read can wait for ever when the connection dies; closing the stream ends it
            Thread guard = Thread.startVirtualThread(() -> {
                try {
                    while (!token.isCancelled() && System.currentTimeMillis() - heard.get() < STALLED_MS) Thread.sleep(200);
                    in.close();
                } catch (InterruptedException | IOException e) {
                    // the download is over
                }
            });
            try (in; OutputStream out = Files.newOutputStream(to)) {
                if (a.statusCode() != 200) throw new IOException("HTTP " + a.statusCode());
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) {
                    heard.set(System.currentTimeMillis());
                    done += n;
                    if (done > file.size()) break;
                    sha.update(buf, 0, n);
                    out.write(buf, 0, n);
                    progress.progress(0.9 * done / file.size(), tr("скачано {0} из {1}", Format.bytes(done), Format.bytes(file.size())));
                }
            } finally {
                guard.interrupt();
                token.throwIfCancelled();
            }
        } catch (IOException e) {
            token.throwIfCancelled();
            AppLog.warn("Download: " + e);
            throw new ProblemException(tr("Скачивание прервалось. Проверьте интернет и попробуйте ещё раз."));
        }
        if (done != file.size() || !HexFormat.of().formatHex(sha.digest()).equals(file.sha256())) {
            throw new ProblemException(tr("Файл скачался с ошибкой, поэтому он не установлен. Попробуйте ещё раз."));
        }
    }

    static void unzip(Path archive, Path to, CancellationToken token) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                token.throwIfCancelled();
                Path p = to.resolve(e.getName().replace('\\', '/')).normalize();
                if (!p.startsWith(to)) throw new IOException("outside of the archive: " + e.getName());
                if (e.getName().endsWith("/") || e.getName().endsWith("\\")) {
                    Files.createDirectories(p);
                } else {
                    Files.createDirectories(p.getParent());
                    Files.copy(in, p);
                }
            }
        }
    }

    /** The system's own tar keeps the rights to run the program. */
    private static void untar(Path archive, Path to) throws IOException, InterruptedException {
        Process p = Os.command("tar", "-xzf", archive.toString(), "-C", to.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (p.waitFor() != 0) throw new IOException("tar " + p.exitValue());
    }

    // ---- the helper ----

    /** Runs in the helper, without a window: waits for the old copy to close, swaps the files, starts the program. */
    public static void finish(String flag) {
        Exception notClosed = null;
        try {
            var old = ProcessHandle.of(Long.parseLong(flag.substring(FINISH_FLAG.length())));
            if (old.isPresent()) old.get().onExit().get(CLOSE_WAIT_SEC, TimeUnit.SECONDS);
        } catch (TimeoutException | InterruptedException | java.util.concurrent.ExecutionException | NumberFormatException e) {
            notClosed = e;
        }
        AppLog.init(AppPaths.fromEnvironment()); // only now: the old copy was writing to the same file
        if (notClosed != null) {
            AppLog.error("OptiCore did not close, the update is put off", notClosed);
            return;
        }
        Path exe = Path.of(System.getProperty("jpackage.app-path")).toAbsolutePath().normalize();
        Path helper = homeOf(exe);
        Path work = helper == null ? null : helper.getParent();
        if (work == null || !work.endsWith(WORK)) {
            AppLog.warn("Not an update folder: " + exe);
            return;
        }
        Path home = work.getParent();
        boolean ok = false;
        try {
            swap(home, work.resolve("unpacked").resolve("OptiCore"), work.resolve("old"), LOCKED_WAIT_MS);
            ok = true;
            AppLog.info("Updated");
        } catch (IOException e) {
            AppLog.error("The old version stays", e);
        }
        start(home.resolve(helper.relativize(exe)), home, Privileges.RELAUNCH_FLAG, ok ? DONE_FLAG : FAILED_FLAG, "--open=" + SCREEN);
    }

    /**
     * Moves everything the new version consists of into {@code home}, what was there goes to {@code old}.
     * Other files in the folder are not touched. After an error everything is back where it was.
     */
    static void swap(Path home, Path ready, Path old, long waitMs) throws IOException {
        List<Path> names;
        try (Stream<Path> s = Files.list(ready)) {
            names = s.map(Path::getFileName).toList();
        }
        Files.createDirectories(old);
        long until = System.currentTimeMillis() + waitMs;
        List<Path> out = new ArrayList<>();
        List<Path> in = new ArrayList<>();
        try {
            for (Path n : names) {
                if (!Files.exists(home.resolve(n), LinkOption.NOFOLLOW_LINKS)) continue;
                move(home.resolve(n), old.resolve(n), until);
                out.add(n);
            }
            for (Path n : names) {
                move(ready.resolve(n), home.resolve(n), until);
                in.add(n);
            }
        } catch (IOException e) {
            long again = System.currentTimeMillis() + waitMs;
            for (Path n : in) move(home.resolve(n), ready.resolve(n), again);
            for (Path n : out) move(old.resolve(n), home.resolve(n), again);
            throw e;
        }
    }

    /** The closing program, an antivirus or the search of Windows may hold a file for a moment. */
    private static void move(Path from, Path to, long until) throws IOException {
        while (true) {
            try {
                Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException e) {
                if (System.currentTimeMillis() > until) throw e;
                try {
                    Thread.sleep(200);
                } catch (InterruptedException i) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static boolean start(Path exe, Path dir, String... args) {
        List<String> command = new ArrayList<>(List.of(exe.toString()));
        command.addAll(Arrays.asList(args));
        ProcessBuilder b = new ProcessBuilder(command).directory(dir.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        // left by the launcher for its own second start; another copy must not take them for its own
        b.environment().keySet().removeIf(k -> k.startsWith("_JPACKAGE"));
        b.environment().remove("LD_LIBRARY_PATH");
        try {
            b.start();
            return true;
        } catch (IOException e) {
            AppLog.error("Cannot start " + exe, e);
            return false;
        }
    }

    // ---- files ----

    /** At the start of the program: removes the earlier version. The helper may still be closing. */
    public void cleanUpLater() {
        if (home == null || !Files.exists(home.resolve(WORK))) return;
        Thread t = new Thread(() -> cleanUp(home.resolve(WORK), 60_000), "update-cleanup");
        t.setDaemon(true);
        t.start();
    }

    private static void cleanUp(Path dir, long waitMs) {
        long until = System.currentTimeMillis() + waitMs;
        while (true) {
            try {
                deleteTree(dir);
                return;
            } catch (IOException e) {
                if (System.currentTimeMillis() > until) {
                    AppLog.warn("Left after the update: " + e);
                    return;
                }
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException i) {
                    return;
                }
            }
        }
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                if (!Os.LINUX && Files.getAttribute(f, "dos:readonly", LinkOption.NOFOLLOW_LINKS).equals(true)) Files.setAttribute(f, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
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

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Files.copy(p, to.resolve(from.relativize(p).toString()), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
            }
        }
    }
}
