import com.winx.tools.transfer.logic.FileSource;
import com.winx.tools.transfer.logic.FolderSink;
import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Finder;
import com.winx.tools.transfer.proto.Hub;
import com.winx.tools.transfer.proto.Transfer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** The computer's side for check.sh: the same code as in OptiCore, without the window. */
public class PhoneCheck implements Hub.Store, Hub.Events {

    private static Path work;

    @Override public List<Device> load() { return new ArrayList<>(); }
    @Override public void save(List<Device> d) {}
    @Override public void changed() {}
    @Override public void received(Transfer t) { System.out.println("received " + t.path + " " + t.size()); }
    private static final List<String> texts = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override public void text(String text, boolean shared) { texts.add(text); System.out.println((shared ? "shared: " : "copied: ") + text); }
    @Override public void confirmed(boolean paired) { System.out.println("paired: " + paired); }

    @Override
    public CompletableFuture<Boolean> confirm(String name, String code) {
        System.out.println("phone " + name + ", code " + code);
        try {
            Files.writeString(work.resolve("code"), code);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return CompletableFuture.completedFuture(true);
    }

    private static void until(String what, int seconds, BooleanSupplier ready) throws Exception {
        for (int i = 0; i < seconds * 10 && !ready.getAsBoolean(); i++) Thread.sleep(100);
        if (!ready.getAsBoolean()) throw new IllegalStateException("not in time: " + what);
        System.out.println("ok: " + what);
    }

    private static boolean sent(Hub h) {
        return h.transfers().stream().filter(t -> !t.incoming).allMatch(t -> t.state() == Transfer.State.DONE);
    }

    /** Arguments: working folder, which has "to-phone" inside. */
    public static void main(String[] a) throws Exception {
        work = Path.of(a[0]);
        CompletableFuture<Finder.Found> found = new CompletableFuture<>();
        try (Finder f = new Finder(Hub.PORT, 500, () -> List.of("127.0.0.1"), found::complete)) {
            System.out.println("found: " + found.get(30, TimeUnit.SECONDS));
        }
        PhoneCheck me = new PhoneCheck();
        Hub hub = new Hub(Hub.newId(), "CHECK-PC", me, new FolderSink(() -> work.resolve("from-phone")), me);
        if (!hub.pair("127.0.0.1", Hub.PORT)) throw new IllegalStateException("not paired");

        long start = System.nanoTime();
        hub.send(FileSource.of(List.of(work.resolve("to-phone"))));
        until("files are on the phone", 180, () -> sent(hub));
        System.out.printf("%.1f s%n", (System.nanoTime() - start) / 1e9);
        Files.writeString(work.resolve("sent"), "");

        Device d = hub.peer();
        hub.disconnect();
        until("disconnected", 10, () -> hub.peer() == null);
        Thread.sleep(1000);
        hub.connect(d, "127.0.0.1", Hub.PORT);
        until("connected again without a code", 10, () -> hub.peer() != null);
        Files.writeString(work.resolve("again"), "");

        until("file from the phone", 120, () -> hub.transfers().stream().anyMatch(t -> t.incoming && t.state() == Transfer.State.DONE));
        Files.writeString(work.resolve("back"), "");

        until("link from the phone", 60, () -> texts.contains("https://example.com/?a=b"));
        Files.writeString(work.resolve("link"), "");
        for (int i = 0; i < 60 && !Files.exists(work.resolve("home")); i++) Thread.sleep(1000);
        System.out.println(hub.say("Скопировано на ПК 123", false, false)); // the app is not in front now
        Thread.sleep(2000);
        Files.writeString(work.resolve("copied"), "");
        until("the clipboard of the phone came back", 60, () -> texts.contains("Скопировано на ПК 123"));
        Thread.sleep(8000); // pictures of the connected phone
        System.exit(0);
    }
}
