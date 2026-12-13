package com.winx.tools.preview.logic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What is inside an archive; nothing is unpacked. Zip is read here, RAR, 7z, tar and the rest by tar.exe
 * of Windows itself.
 *
 * @param cut there is more than what was read
 */
public record ArchiveList(List<Entry> entries, boolean cut) {

    /** @param name path inside the archive with "/", folders end with it */
    public record Entry(String name, long size) {
        public boolean folder() {
            return name.endsWith("/");
        }
    }

    static final int MAX = 5000;
    private static final long TIMEOUT_MS = 20_000;
    private static final Pattern LINE = Pattern.compile("^(\\S{10})\\S*\\s+\\S+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+\\S+\\s+\\S+\\s+\\S+ (.*)$");

    public static ArchiveList read(Path p) throws IOException, InterruptedException {
        String e = FileKind.extension(p);
        if (e.matches("zip|jar|apk|cbz")) {
            try {
                return zip(p);
            } catch (IOException | RuntimeException ex) {
                // unusual zip: Windows may know it
            }
        }
        return tar(p);
    }

    private static ArchiveList zip(Path p) throws IOException {
        List<Entry> out = new ArrayList<>();
        // names not marked as UTF-8 come from old Windows archivers, which used the DOS page
        try (ZipFile z = new ZipFile(p.toFile(), Charset.isSupported("IBM866") ? Charset.forName("IBM866") : Charset.defaultCharset())) {
            var all = z.entries();
            while (all.hasMoreElements() && out.size() < MAX) {
                ZipEntry e = all.nextElement();
                out.add(new Entry(e.getName().replace('\\', '/'), Math.max(0, e.getSize())));
            }
            return new ArchiveList(out, all.hasMoreElements());
        }
    }

    /** Lists the archive with the tar.exe of Windows. A guard stops it when a damaged file makes it hang. */
    private static ArchiveList tar(Path p) throws IOException, InterruptedException {
        Process tar = new ProcessBuilder(System.getenv("SystemRoot") + "\\System32\\tar.exe", "-tvf", p.toAbsolutePath().toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        tar.getOutputStream().close();
        Thread guard = new Thread(() -> {
            try {
                if (!tar.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) tar.destroyForcibly();
            } catch (InterruptedException e) {
                tar.destroyForcibly();
            }
        }, "archive-timeout");
        guard.setDaemon(true);
        guard.start();
        List<Entry> out = new ArrayList<>();
        boolean cut = false;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(tar.getInputStream(), ansi()))) {
            for (String l; (l = r.readLine()) != null; ) {
                if (out.size() >= MAX) {
                    cut = true;
                    break;
                }
                Entry e = line(l);
                if (e != null) out.add(e);
            }
        } finally {
            tar.destroyForcibly();
            guard.interrupt();
        }
        int code = tar.waitFor();
        if (out.isEmpty() && code != 0) throw new IOException("tar " + code);
        return new ArchiveList(out, cut || code != 0);
    }

    /** One line of "tar -tv": mode, links, owner, group, size, date, name. */
    static Entry line(String l) {
        Matcher m = LINE.matcher(l);
        if (!m.matches()) return null;
        String name = m.group(3);
        if (m.group(1).startsWith("d") && !name.endsWith("/")) name += "/";
        return new Entry(name, Long.parseLong(m.group(2)));
    }

    private static Charset ansi() {
        String n = System.getProperty("sun.jnu.encoding", "");
        return Charset.isSupported(n) ? Charset.forName(n) : Charset.defaultCharset();
    }
}
