package com.winx.tools.transfer.proto;

import com.winx.tools.transfer.logic.FileSource;
import com.winx.tools.transfer.logic.FolderSink;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** The computer and the "phone" on one computer, only on its internal address. */
@Timeout(60)
class TransferTest {

    private static final String HERE = "127.0.0.1";

    /** One side with its memory and folder. */
    private static final class Side implements Hub.Store, Hub.Events {
        final Path folder;
        final List<Device> kept = new CopyOnWriteArrayList<>();
        final BlockingQueue<String> codes = new LinkedBlockingQueue<>();
        final BlockingQueue<String> texts = new LinkedBlockingQueue<>();
        boolean says = true;
        Hub hub;

        Side(Path folder, String name) throws IOException {
            this.folder = Files.createDirectories(folder);
            hub = new Hub(Hub.newId(), name, this, new FolderSink(() -> folder), this);
        }

        @Override public List<Device> load() { return kept; }
        @Override public void save(List<Device> d) { kept.clear(); kept.addAll(d); }
        @Override public void changed() {}
        @Override public void received(Transfer t) {}
        @Override public void confirmed(boolean paired) {}
        @Override public void text(String text, boolean shared) { texts.add((shared ? "shared " : "copied ") + text); }

        @Override
        public CompletableFuture<Boolean> confirm(String name, String code) {
            codes.add(name + " " + code);
            return CompletableFuture.completedFuture(says);
        }
    }

    @TempDir Path dir;
    private Side pc;
    private Side phone;
    private PhoneServer server;

    @BeforeEach
    void start() throws Exception {
        pc = new Side(dir.resolve("pc"), "Компьютер");
        phone = new Side(dir.resolve("phone"), "Телефон");
        server = serverOnAFreePort();
    }

    /** The same number has to be free for TCP and UDP, and Windows keeps whole ranges of them for itself. */
    private PhoneServer serverOnAFreePort() throws IOException {
        for (int left = 50; ; left--) {
            try {
                return new PhoneServer(phone.hub, InetAddress.getLoopbackAddress(), java.util.concurrent.ThreadLocalRandom.current().nextInt(20_000, 32_000));
            } catch (java.net.BindException e) {
                if (left == 0) throw e;
            }
        }
    }

    @AfterEach
    void stop() {
        pc.hub.close();
        phone.hub.close();
        server.close();
    }

    private static void until(String what, BooleanSupplier ready) throws InterruptedException {
        boolean ok = ready.getAsBoolean(); // once true, not asked again: asking may itself connect
        for (int i = 0; i < 3000 && !ok; i++) {
            Thread.sleep(10);
            ok = ready.getAsBoolean();
        }
        assertTrue(ok, what);
    }

    private void pair() throws Exception {
        assertTrue(pc.hub.pair(HERE, server.port()));
        until("phone is connected", () -> phone.hub.peer() != null);
    }

    private Path file(String name, int size, int seed) throws IOException {
        byte[] b = new byte[size];
        new Random(seed).nextBytes(b);
        Path p = dir.resolve("from").resolve(name);
        Files.createDirectories(p.getParent());
        return Files.write(p, b);
    }

    private static void same(Path a, Path b) throws IOException {
        assertEquals(-1, Files.mismatch(a, b), b.toString());
    }

    private static boolean allDone(Hub h) {
        return !h.transfers().isEmpty() && h.transfers().stream().allMatch(t -> t.state() == Transfer.State.DONE);
    }

    private static List<String> names(Path folder) throws IOException {
        try (var all = Files.walk(folder)) {
            return all.filter(Files::isRegularFile).map(f -> folder.relativize(f).toString().replace('\\', '/')).sorted().toList();
        }
    }

    @Test
    void pairsOnceAndConnectsAgainWithoutQuestions() throws Exception {
        pair();
        String a = pc.codes.poll(1, TimeUnit.SECONDS);
        String b = phone.codes.poll(1, TimeUnit.SECONDS);
        assertTrue(a.matches("Телефон \\d{3} \\d{3}"), a);
        assertEquals(a.substring(a.length() - 7), b.substring(b.length() - 7), "the same digits on both");
        pc.hub.disconnect();
        until("phone knows about the end", () -> phone.hub.peer() == null);
        pc.hub.connect(pc.kept.get(0), HERE, server.port());
        until("connected again", () -> pc.hub.peer() != null && phone.hub.peer() != null);
        assertTrue(pc.codes.isEmpty() && phone.codes.isEmpty());
    }

    @Test
    void nothingIsRememberedWhenOneSideSaysNo() throws Exception {
        for (int i = 0; i < 40; i++) { // who hangs up first is a matter of luck
            phone.says = i % 2 == 0;
            pc.says = !phone.says;
            assertFalse(pc.hub.pair(HERE, server.port()));
            Thread.sleep(20); // the phone finishes the last meeting
        }
        assertTrue(pc.kept.isEmpty());
        assertTrue(phone.kept.isEmpty());
        assertNull(pc.hub.peer());
        assertNull(phone.hub.peer());
    }

    @Test
    void textsGoBothWaysAndWaitForTheConnection() throws Exception {
        assertEquals(Hub.Said.NOT_CONNECTED, pc.hub.say("старое", false, false));
        assertEquals(Hub.Said.WAITS, phone.hub.say("https://example.com/?q=ё", true, true));
        pair();
        assertEquals("shared https://example.com/?q=ё", pc.texts.poll(5, TimeUnit.SECONDS));
        assertEquals(Hub.Said.SENT, pc.hub.say("Привет\n\uD83D\uDE00", false, false));
        assertEquals("copied Привет\n\uD83D\uDE00", phone.texts.poll(5, TimeUnit.SECONDS));
        String longest = "я".repeat(Link.MAX_TEXT / 2);
        assertEquals(Hub.Said.SENT, phone.hub.say(longest, false, true));
        assertEquals("copied " + longest, pc.texts.poll(5, TimeUnit.SECONDS));
        assertEquals(Hub.Said.TOO_LONG, phone.hub.say(longest + "я", false, true));
        assertTrue(pc.texts.isEmpty() && phone.texts.isEmpty());
        assertNotNull(pc.hub.peer());
    }

    @Test
    void textsDoNotSpoilFilesOnTheWay() throws Exception {
        pair();
        Path big = file("big.bin", 30_000_000, 3);
        pc.hub.send(FileSource.of(List.of(big)));
        for (int i = 0; i < 50; i++) pc.hub.say("text " + i, false, false);
        for (int i = 0; i < 50; i++) assertEquals("copied text " + i, phone.texts.poll(5, TimeUnit.SECONDS));
        until("file is sent", () -> allDone(pc.hub));
        same(big, phone.folder.resolve("big.bin"));
    }

    @Test
    void strangersAreNotLetIn() throws Exception {
        pair();
        pc.hub.disconnect();
        until("free", () -> phone.hub.peer() == null);
        Device real = pc.kept.get(0);
        byte[] wrong = real.secret().clone();
        wrong[5] ^= 1;
        assertThrows(IOException.class, () -> pc.hub.connect(new Device(real.id(), real.name(), wrong, HERE), HERE, server.port()));
        assertNull(phone.hub.peer());
        phone.hub.forget(phone.kept.get(0));
        RefusedException e = assertThrows(RefusedException.class, () -> pc.hub.connect(real, HERE, server.port()));
        assertFalse(e.busy);
    }

    @Test
    void rubbishDoesNotStopTheServer() throws Exception {
        for (int i = 0; i < 20; i++) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(HERE, server.port()));
                byte[] b = new byte[200];
                new Random(i).nextBytes(b);
                s.getOutputStream().write(b);
            }
        }
        // only a few strangers are heard at once: the next one may be turned away until they are gone
        until("a real computer gets in", () -> {
            try {
                return pc.hub.pair(HERE, server.port());
            } catch (IOException e) {
                return false;
            }
        });
        assertNotNull(pc.hub.peer());
    }

    @Test
    void filesGoBothWaysAtOnceAndArriveUnchanged() throws Exception {
        pair();
        List<Path> there = new ArrayList<>();
        List<Path> back = new ArrayList<>();
        int[] sizes = {0, 1, Channel.CHUNK - 1, Channel.CHUNK, Channel.CHUNK + 1, 30_000_000};
        for (int i = 0; i < sizes.length; i++) {
            there.add(file("туда " + i + ".bin", sizes[i], i));
            back.add(file("обратно " + i + ".bin", sizes[i], i + 50));
        }
        pc.hub.send(FileSource.of(there));
        phone.hub.send(FileSource.of(back));
        until("all there", () -> pc.hub.transfers().size() == 12 && allDone(pc.hub) && phone.hub.transfers().size() == 12 && allDone(phone.hub));
        for (Path p : there) same(p, phone.folder.resolve(p.getFileName()));
        for (Path p : back) same(p, pc.folder.resolve(p.getFileName()));
        assertEquals(Files.getLastModifiedTime(there.get(1)).toMillis(), Files.getLastModifiedTime(phone.folder.resolve("туда 1.bin")).toMillis());
    }

    @Test
    void folderKeepsItsStructureAndNothingIsOverwritten() throws Exception {
        pair();
        file("Отпуск/фото.jpg", 10, 1);
        file("Отпуск/день 2/видео.mp4", 10, 2);
        for (int i = 0; i < 2; i++) pc.hub.send(FileSource.of(List.of(dir.resolve("from/Отпуск"))));
        until("sent", () -> pc.hub.transfers().size() == 4 && allDone(pc.hub));
        assertEquals(List.of("Отпуск/день 2/видео (2).mp4", "Отпуск/день 2/видео.mp4", "Отпуск/фото (2).jpg", "Отпуск/фото.jpg"), names(phone.folder));
    }

    @Test
    void filesChosenBeforeTheConnectionGoWhenItAppears() throws Exception {
        pc.hub.send(FileSource.of(List.of(file("раньше.txt", 100, 1))));
        assertEquals(Transfer.State.WAITING, pc.hub.transfers().get(0).state());
        pair();
        until("sent", () -> allDone(pc.hub));
        assertEquals(List.of("раньше.txt"), names(phone.folder));
    }

    /** A source that can be held in the middle. */
    private record Slow(Path file, CompletableFuture<Void> go) implements Source {
        @Override public String path() { return file.getFileName().toString(); }
        @Override public long size() { return file.toFile().length(); }
        @Override public long modified() { return 0; }

        @Override
        public InputStream open() throws IOException {
            InputStream in = Files.newInputStream(file);
            return new InputStream() {
                private long at;
                @Override public int read() { throw new IllegalStateException(); }
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    if (at >= 2_000_000) go.join();
                    int n = in.read(b, off, Math.min(len, 100_000));
                    at += n;
                    return n;
                }
                @Override public void close() throws IOException { in.close(); }
            };
        }
    }

    @Test
    void brokenConnectionSendsTheFileAgain() throws Exception {
        pair();
        Path big = file("большой.bin", 5_000_000, 3);
        CompletableFuture<Void> go = new CompletableFuture<>();
        pc.hub.send(List.of(new Slow(big, go)));
        until("half is there", () -> !phone.hub.transfers().isEmpty() && phone.hub.transfers().get(0).done() > 1_000_000);
        phone.hub.disconnect();
        until("both know", () -> pc.hub.peer() == null && phone.hub.peer() == null);
        go.complete(null);
        until("the half is deleted", () -> {
            try { return names(phone.folder).isEmpty(); } catch (IOException e) { return false; }
        });
        assertEquals(Transfer.State.WAITING, pc.hub.transfers().get(0).state());
        pc.hub.connect(pc.kept.get(0), HERE, server.port());
        until("sent", () -> allDone(pc.hub));
        same(big, phone.folder.resolve("большой.bin"));
    }

    @Test
    void cancelledOnEitherSide() throws Exception {
        pair();
        for (boolean here : new boolean[]{true, false}) {
            CompletableFuture<Void> go = new CompletableFuture<>();
            int n = phone.hub.transfers().size();
            pc.hub.send(List.of(new Slow(file("отмена.bin", 5_000_000, 3), go)));
            until("begun", () -> phone.hub.transfers().size() > n && phone.hub.transfers().get(0).done() > 1_000_000);
            Hub who = here ? pc.hub : phone.hub;
            who.cancel(who.transfers().get(0));
            go.complete(null);
            until("over", () -> !pc.hub.transfers().get(0).active() && !phone.hub.transfers().get(0).active());
            assertEquals(Transfer.State.CANCELLED, phone.hub.transfers().get(0).state());
            assertEquals(here ? Transfer.State.CANCELLED : Transfer.State.FAILED, pc.hub.transfers().get(0).state());
        }
        pc.hub.send(FileSource.of(List.of(file("после.txt", 10, 1))));
        until("the connection lives on", () -> pc.hub.transfers().get(0).state() == Transfer.State.DONE);
        assertEquals(List.of("после.txt"), names(phone.folder));
    }

    @Test
    void oneMissingFileDoesNotStopTheOthers() throws Exception {
        pair();
        Path gone = file("исчез.txt", 10, 1);
        List<FileSource> list = FileSource.of(List.of(gone, file("есть.txt", 10, 2)));
        Files.delete(gone);
        pc.hub.send(list);
        until("the second is there", () -> pc.hub.transfers().get(0).state() == Transfer.State.DONE);
        assertEquals(Transfer.Problem.NOT_READ, pc.hub.transfers().get(1).problem());
    }

    @Test
    void phoneIsFound() throws Exception {
        BlockingQueue<Finder.Found> found = new LinkedBlockingQueue<>();
        // port 0 of the network would reach nobody: only the known address is asked here
        try (Finder f = new Finder(server.port(), 200, () -> List.of(HERE), found::add)) {
            Finder.Found x = found.poll(5, TimeUnit.SECONDS);
            assertEquals(new Finder.Found(phone.hub.id(), "Телефон", HERE, server.port()), x);
        }
    }

    @Test
    void namesStayInsideTheFolder() {
        assertEquals("etc/passwd", SafeName.path("../../etc/passwd"));
        assertEquals("C_/Windows/x.exe", SafeName.path("C:\\Windows\\x.exe"));
        assertEquals("a_b_.txt", SafeName.path("a:b?.txt"));
        assertEquals("_con.txt", SafeName.path("con.txt"));
        assertEquals("фото.jpg", SafeName.path("фото.jpg. . "));
        assertEquals("file", SafeName.path("/../.."));
        assertEquals("photogpj.exe", SafeName.path("photo\u202Egpj.exe"));
        assertTrue(SafeName.path("я".repeat(500) + ".jpeg").length() == 150 && SafeName.path("я".repeat(500) + ".jpeg").endsWith(".jpeg"));
    }

    @Test
    void hkdfIsTheStandardOne() throws Exception {
        // computed by another implementation that passes the RFC 5869 examples
        assertEquals("e459912fcb8cb0fceaac144403aaa345eaa3416c48399c4d8a209ba54881eaf13d3245e3ddcd4526af034e444c525688bea930a0f13cbc46d56c5231db2570315ed51d011da2",
                Handshake.hex(Crypto.hkdf(Handshake.unhex("0b".repeat(22)), Handshake.unhex("000102030405060708090a0b0c"), "OptiCore", 70)));
        byte[] a = Crypto.newKeys().getPublic().getEncoded();
        a[a.length - 1] ^= 1;
        assertThrows(java.security.GeneralSecurityException.class, () -> Crypto.agree(Crypto.newKeys(), a));
    }
}
