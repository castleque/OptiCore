package com.winx.update;

import com.sun.net.httpserver.HttpServer;
import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Finding a new version, downloading it and swapping the folders, with a server on this computer instead of GitHub. */
class UpdateTest {

    @TempDir Path dir;
    private HttpServer server;
    private String base;
    private final Map<String, byte[]> pages = new HashMap<>();
    private int code = 200;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            byte[] b = pages.get(x.getRequestURI().getPath());
            x.sendResponseHeaders(b == null ? 404 : code, b == null ? -1 : b.length);
            try (OutputStream o = x.getResponseBody()) {
                if (b != null) o.write(b);
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private String json(String tag, String name, byte[] file) throws Exception {
        return "{\"tag_name\":\"" + tag + "\",\"assets\":[{\"name\":\"" + name + "\",\"size\":" + file.length + ",\"digest\":\"sha256:" + sha(file)
                + "\",\"browser_download_url\":\"" + base + "/dl/" + name + "\"}]}";
    }

    private Updater updater(String current) {
        return new Updater(base + "/api", base + "/raw", base + "/dl/", current);
    }

    @Test
    void versionsAreComparedByNumbers() {
        assertTrue(Release.newer("12.10", "12.9"));
        assertTrue(Release.newer("13.0", "12.9"));
        assertTrue(Release.newer("12.0.1", "12.0"));
        assertFalse(Release.newer("12.0", "12.0"));
        assertFalse(Release.newer("11.9", "12.0"));
    }

    @Test
    void findsANewVersionAndItsNews() throws Exception {
        pages.put("/api/releases/latest", json("v12.2", "OptiCore-12.2-windows-x64.zip", new byte[]{1}).getBytes());
        pages.put("/raw/v12.2/src/main/resources/com/winx/news.txt",
                "## 12.2 | 1.1.2027 | Два\n- б\n\n## 12.1 | 1.1.2027 | Раз\n- а\n\n## 12.0 | 1.1.2027 | Старое\n- в\n".getBytes(StandardCharsets.UTF_8));
        try (Updater u = updater("12.0")) {
            u.ask();
            assertEquals(Updater.State.AVAILABLE, u.state());
            assertEquals("12.2", u.release().version());
            assertNotNull(u.release().asset("-windows-x64.zip"));
            assertEquals(List.of("12.2", "12.1"), u.news().stream().map(e -> e.version()).toList());
        }
        try (Updater u = updater("12.2")) {
            u.ask();
            assertEquals(Updater.State.LATEST, u.state());
            assertNull(u.release());
        }
    }

    @Test
    void aVersionForTheOtherSystemIsNotOffered() throws Exception {
        String other = com.winx.core.Os.pick("Linux: ", "Windows: ");
        String page = "/raw/v12.3/src/main/resources/com/winx/news.txt";
        pages.put("/api/releases/latest", json("v12.3", "OptiCore-12.3-windows-x64.zip", new byte[]{1}).getBytes());
        pages.put(page, ("## 12.3 | 1.1.2027 | Три\n- " + other + "а\n\n## 12.2 | 1.1.2027 | Два\n- б\n- " + other + "в\n\n## 12.1 | 1.1.2027 | Раз\n- г\n").getBytes(StandardCharsets.UTF_8));
        try (Updater u = updater("12.2")) {
            u.ask();
            assertEquals(Updater.State.LATEST, u.state());
            assertNull(u.release());
            assertEquals(List.of(), u.news());
            pages.remove(page); // nobody knows what is in it
            u.ask();
            assertEquals(Updater.State.AVAILABLE, u.state());
        }
    }

    /** One of the versions in between is for this system: the newest one is offered, with only that in the news. */
    @Test
    void aVersionMissedEarlierIsStillOffered() throws Exception {
        String other = com.winx.core.Os.pick("Linux: ", "Windows: ");
        pages.put("/api/releases/latest", json("v12.3", "OptiCore-12.3-windows-x64.zip", new byte[]{1}).getBytes());
        pages.put("/raw/v12.3/src/main/resources/com/winx/news.txt",
                ("## 12.3 | 1.1.2027 | Три\n- " + other + "а\n\n## 12.2 | 1.1.2027 | Два\n- б\n- " + other + "в\n").getBytes(StandardCharsets.UTF_8));
        try (Updater u = updater("12.1")) {
            u.ask();
            assertEquals("12.3", u.release().version());
            assertEquals(1, u.news().size());
            assertEquals(List.of("б"), u.news().get(0).items());
        }
    }

    @Test
    void testVersionsAreOfferedOnlyToThoseWhoAskedForThem() throws Exception {
        String usual = json("v12.1", "OptiCore-12.1-windows-x64.zip", new byte[]{1});
        String test = json("v12.10", "OptiCore-12.10-windows-x64.zip", new byte[]{2}).replace("{\"tag_name\"", "{\"prerelease\":true,\"tag_name\"");
        String older = test.replace("12.10", "12.9");
        pages.put("/api/releases/latest", usual.getBytes());
        pages.put("/api/releases", ("[{\"tag_name\":\"notes\",\"assets\":[]}," + older + "," + test + "," + usual + "]").getBytes());
        try (Updater u = updater("12.1")) {
            u.ask();
            assertEquals(Updater.State.LATEST, u.state());
            boolean[] wanted = {true};
            u.testVersions(() -> wanted[0]);
            u.ask();
            assertEquals("12.10", u.release().version());
            assertTrue(u.release().test());
            assertNotNull(u.release().asset("-windows-x64.zip"));
            wanted[0] = false;
            u.ask();
            assertEquals(Updater.State.LATEST, u.state());
            assertNull(u.release());
        }
        try (Updater u = updater("12.11")) { // newer than everything published: nothing older is offered
            u.testVersions(() -> true);
            u.ask();
            assertEquals(Updater.State.LATEST, u.state());
        }
        assertFalse(Release.parse(usual, "").test());
        for (String bad : List.of("[]", "{}", "<html>", "[1]"))
            assertThrows(IllegalArgumentException.class, () -> Release.newest(bad, ""));
    }

    @Test
    void anyVersionThatCanUpdateItselfCanBeChosen() throws Exception {
        String v130 = json("v13.0", "OptiCore-13.0-windows-x64.zip", new byte[]{3}).replace("{\"tag_name\"", "{\"prerelease\":true,\"tag_name\"");
        String v129 = json("v12.9", "OptiCore-12.9-windows-x64.zip", new byte[]{2});
        String v1210 = json("v12.10", "OptiCore-12.10-windows-x64.zip", new byte[]{4});
        String v120 = json("v12.0", "OptiCore-12.0-windows-x64.zip", new byte[]{1});
        String v118 = json("v11.8", "OptiCore-11.8-windows-x64.zip", new byte[]{1});
        pages.put("/api/releases", ("[" + v129 + "," + v118 + "," + v130 + ",{\"tag_name\":\"notes\",\"assets\":[]}," + v120 + "," + v1210 + "]").getBytes());
        try (Updater u = updater("12.9")) {
            assertEquals(List.of("12.10", "12.9", "12.0"), u.versions().get().stream().map(Release::version).toList(), "11.8 cannot update itself, 13.0 is a test");
            u.testVersions(() -> true);
            assertEquals(List.of("13.0", "12.10", "12.9", "12.0"), u.versions().get().stream().map(Release::version).toList());
            assertEquals("12.9", u.current());
        }
        code = 500;
        try (Updater u = updater("12.9")) {
            java.util.concurrent.ExecutionException e = assertThrows(java.util.concurrent.ExecutionException.class, () -> u.versions().get());
            assertTrue(e.getCause().getMessage().startsWith("Не удалось получить список версий"), e.getCause().getMessage());
        }
    }

    @Test
    void badAnswersAreExplained() {
        try (Updater u = updater("12.0")) {
            u.ask(); // 404
            assertEquals(Updater.State.FAILED, u.state());
            pages.put("/api/releases/latest", "<html>".getBytes());
            u.ask();
            assertEquals(Updater.State.FAILED, u.state());
            code = 403;
            u.ask();
            assertTrue(u.problem().contains("подождать"));
        }
    }

    @Test
    void filesFromOtherPlacesAreNotTaken() throws Exception {
        String good = json("v1.0", "a.zip", new byte[]{1});
        assertEquals(1, Release.parse(good, base + "/dl/").assets().size());
        assertTrue(Release.parse(good, "https://github.com/").assets().isEmpty());
        assertTrue(Release.parse(good.replace("sha256:", "md5:"), base + "/dl/").assets().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Release.parse("{\"tag_name\":\"latest\",\"assets\":[]}", ""));
    }

    @Test
    void aDamagedFileIsRefused() throws Exception {
        byte[] file = new byte[200_000];
        pages.put("/dl/a", file);
        Path to = dir.resolve("a");
        Installer.download(new Release.Asset("a", base + "/dl/a", file.length, sha(file)), to, ProgressListener.NONE, new CancellationToken());
        assertEquals(file.length, Files.size(to));
        for (Release.Asset bad : List.of(new Release.Asset("a", base + "/dl/a", file.length, sha(new byte[1])),
                new Release.Asset("a", base + "/dl/a", file.length - 1, sha(file)), new Release.Asset("a", base + "/dl/a", file.length + 1, sha(file)),
                new Release.Asset("a", base + "/dl/none", file.length, sha(file)))) {
            assertThrows(Installer.ProblemException.class, () -> Installer.download(bad, to, ProgressListener.NONE, new CancellationToken()));
        }
        CancellationToken stopped = new CancellationToken();
        stopped.cancel();
        assertThrows(CancellationException.class, () -> Installer.download(new Release.Asset("a", base + "/dl/a", file.length, sha(file)), to, ProgressListener.NONE, stopped));
    }

    @Test
    void unpacksOnlyInsideItsFolder() throws Exception {
        Path zip = dir.resolve("a.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip))) {
            z.putNextEntry(new ZipEntry("OptiCore\\app\\winx.jar")); // Compress-Archive of old PowerShell writes it so
            z.write(1);
            z.putNextEntry(new ZipEntry("../out.txt"));
            z.write(1);
        }
        Path to = Files.createDirectory(dir.resolve("to"));
        assertThrows(IOException.class, () -> Installer.unzip(zip, to, new CancellationToken()));
        assertTrue(Files.exists(to.resolve("OptiCore/app/winx.jar")));
        assertFalse(Files.exists(dir.resolve("out.txt")));
    }

    private Path tree(String name, String text) throws IOException {
        Path d = Files.createDirectories(dir.resolve(name));
        Files.createDirectories(d.resolve("app"));
        Files.writeString(d.resolve("app/a.jar"), text);
        Files.writeString(d.resolve("OptiCore.exe"), text);
        return d;
    }

    @Test
    void swapReplacesOnlyTheProgram() throws Exception {
        Path home = tree("home", "old");
        Files.writeString(home.resolve("app/gone.jar"), "old");
        Files.writeString(home.resolve("my notes.txt"), "mine");
        Installer.swap(home, tree("ready", "new"), dir.resolve("old"), 0);
        assertEquals("new", Files.readString(home.resolve("app/a.jar")));
        assertEquals("new", Files.readString(home.resolve("OptiCore.exe")));
        assertFalse(Files.exists(home.resolve("app/gone.jar")));
        assertEquals("mine", Files.readString(home.resolve("my notes.txt")));
    }

    @Test
    void afterAFailureTheOldVersionIsBack() throws Exception {
        Path home = tree("home", "old");
        Path old = Files.createDirectories(dir.resolve("old/app/busy")).getParent().getParent(); // the place is taken: the move fails
        assertThrows(IOException.class, () -> Installer.swap(home, tree("ready", "new"), old, 0));
        assertEquals("old", Files.readString(home.resolve("app/a.jar")));
        assertEquals("old", Files.readString(home.resolve("OptiCore.exe")));
    }
}
