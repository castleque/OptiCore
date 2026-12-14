package com.winx.tools.transfer;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.Background;
import com.winx.core.NativeLoop;
import com.winx.core.Os;
import com.winx.core.Settings;
import com.winx.tools.OverviewCard;
import com.winx.tools.ResidentTool;
import com.winx.tools.clipboard.logic.WinClipboard;
import com.winx.tools.transfer.logic.DeviceStore;
import com.winx.tools.transfer.logic.FileSource;
import com.winx.tools.transfer.logic.FolderSink;
import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Finder;
import com.winx.tools.transfer.proto.Hub;
import com.winx.tools.transfer.proto.RefusedException;
import com.winx.tools.transfer.proto.Transfer;
import com.winx.ui.Desktop;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** Files between this computer and an Android phone over the local network: no internet, no account. */
public final class TransferTool implements ResidentTool {

    /** A phone that has not answered for this long is not here. */
    private static final long GONE_MS = 12_000;
    private static final int ASK_MS = 3000;

    /** A phone in the list: near, paired, or both. {@code address} is null when it is not near. */
    record Phone(String id, String name, String address, int port, boolean paired) {}

    private record Seen(Finder.Found phone, long time) {}

    private final AppContext ctx;
    private final ScheduledExecutorService work = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "transfer-work");
        t.setDaemon(true);
        return t;
    });
    private final ReadOnlyIntegerWrapper changes = new ReadOnlyIntegerWrapper();
    private final AtomicBoolean telling = new AtomicBoolean();
    private final Map<String, Seen> near = new TreeMap<>();
    private final AtomicBoolean connecting = new AtomicBoolean();
    private final AtomicInteger fresh = new AtomicInteger();
    /** The user pressed "disconnect": do not connect again by ourselves. */
    private volatile String left;
    /** The phone does not know us any more. */
    private volatile String forgotten;
    private volatile CodeDialog dialog;
    private volatile String lastText;
    private volatile String said;
    private volatile long saidAt;
    private Consumer<String> keeper = t -> { };
    private Hub hub;
    private Finder finder;

    public TransferTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "transfer"; }
    @Override public String title() { return tr("ПЕРЕДАЧА"); }
    @Override public String screenTitle() { return tr("Передача файлов на телефон"); }
    @Override public String description() { return tr("Файлы идут напрямую между компьютером и телефоном Android: без интернета, без аккаунта и без сжатия."); }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        start();
        return new TransferView(ctx, this);
    }

    @Override
    public OverviewCard overviewCard() {
        Device d = hub == null ? null : hub.peer();
        return new OverviewCard(List.of(tr("Файлы на телефон и обратно без интернета."),
                d == null ? tr("Телефон не подключён") : tr("Соединено: {0}", d.name())), tr("ОТКРЫТЬ"));
    }

    @Override
    public void begin() {
        if (ctx.settings().transfer.enabled) apply();
        applyClipboard();
    }

    /** @param keeper gets texts from the phone: the history of the clipboard */
    public void onText(Consumer<String> keeper) {
        this.keeper = keeper;
    }

    /** Makes the saved switch of the shared clipboard work. */
    void applyClipboard() {
        if (Os.LINUX) return; // it does not tell other programs that something was copied
        if (ctx.settings().transfer.clipboard) {
            start();
            NativeLoop.shared().clipboard(id(), () -> work.schedule(this::copied, 120, TimeUnit.MILLISECONDS));
        } else if (NativeLoop.started()) {
            NativeLoop.shared().clipboard(id(), null);
        }
    }

    private void copied() {
        if (!ctx.settings().transfer.clipboard || hub.peer() == null) return;
        try {
            String t = WinClipboard.readText();
            // programs often tell about one copy several times
            if (t == null || t.isEmpty() || t.equals(said) && System.currentTimeMillis() - saidAt < 2000) return;
            Hub.Said s = hub.say(t.replace("\r\n", "\n"), false, false);
            said = t;
            saidAt = System.currentTimeMillis();
            if (s != Hub.Said.SENT) AppLog.warn("Copied text is not on the phone: " + s);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | Error e) {
            AppLog.error("Clipboard is not read", e);
        }
    }

    /** The beginning of the last text from the phone; null = there was none. */
    String lastText() {
        return lastText;
    }

    /** Only a lone web address: anything else Windows could start as a program. */
    static boolean isLink(String text) {
        return text.length() <= 4000 && text.matches("(?i)https?://[\\p{L}\\p{N}\\[][^\\s\"<>]*");
    }

    /** Makes the saved switch work: to stay in touch with the phone without the window. */
    void apply() {
        boolean on = ctx.settings().transfer.enabled;
        Background.set(id(), on);
        if (on) start();
    }

    /** Files are going to or from the phone right now. */
    public synchronized boolean transferring() {
        return hub != null && hub.busy();
    }

    synchronized Hub hub() {
        start();
        return hub;
    }

    /** Starts the server and the search for phones. The name and the id of the computer are made once. */
    private synchronized void start() {
        if (hub == null) {
            Settings.Transfer s = ctx.settings().transfer;
            if (s.id == null) {
                s.id = Hub.newId();
                ctx.saveSettings();
            }
            String name = computerName();
            hub = new Hub(s.id, name, new DeviceStore(ctx.paths().dataDir().resolve("transfer")),
                    new FolderSink(this::folder), new FromHub());
            work.scheduleWithFixedDelay(this::announce, 2, 2, TimeUnit.SECONDS);
        }
        if (finder == null) {
            try {
                finder = new Finder(Hub.PORT, ASK_MS, this::known, this::found);
            } catch (IOException e) {
                AppLog.error("Search for the phone does not start", e);
            }
        }
    }

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        if (Os.LINUX) {
            try {
                name = java.nio.file.Files.readString(Path.of("/etc/hostname")).strip();
            } catch (IOException e) {
                name = null;
            }
        }
        return name == null || name.isEmpty() ? Os.pick("Windows", "Linux") : name;
    }

    Path folder() {
        String f = ctx.settings().transfer.folder;
        return f == null ? AppPaths.downloadsDir().resolve("OptiCore") : Path.of(f);
    }

    // ---------- who is near ----------

    private Collection<String> known() {
        return hub.devices().stream().map(Device::address).filter(Objects::nonNull).toList();
    }

    /** A phone has answered in the network. A paired one is connected at once, unless the user has disconnected it. */
    private void found(Finder.Found f) {
        synchronized (near) {
            near.put(f.id(), new Seen(f, System.currentTimeMillis()));
        }
        changed();
        Device d = hub.device(f.id());
        if (d == null || hub.peer() != null || f.id().equals(left) || f.id().equals(forgotten)) return;
        if (connecting.compareAndSet(false, true)) work.execute(() -> {
            try {
                hub.connect(d, f.address(), f.port());
            } catch (RefusedException e) {
                if (!e.busy) forgotten = d.id();
            } catch (IOException e) {
                AppLog.warn("Phone does not connect: " + e.getMessage());
            } finally {
                connecting.set(false);
                changed();
            }
        });
    }

    /** Near ones first, then paired ones that are away. Without the connected one. */
    List<Phone> phones() {
        List<Phone> out = new ArrayList<>();
        Device peer = hub.peer();
        List<Device> paired = hub.devices();
        synchronized (near) {
            near.values().removeIf(s -> System.currentTimeMillis() - s.time() > GONE_MS);
            for (Seen s : near.values()) {
                Finder.Found f = s.phone();
                if (peer != null && peer.id().equals(f.id())) continue;
                boolean p = paired.stream().anyMatch(d -> d.id().equals(f.id())) && !f.id().equals(forgotten);
                out.add(new Phone(f.id(), f.name(), f.address(), f.port(), p));
            }
        }
        for (Device d : paired) {
            if (peer != null && peer.id().equals(d.id()) || out.stream().anyMatch(p -> p.id().equals(d.id()))) continue;
            out.add(new Phone(d.id(), d.name(), null, 0, true));
        }
        return out;
    }

    /** Pairs or connects. @param result on the FX thread: null when everything is fine, otherwise what to tell */
    void connect(Phone p, Consumer<String> result) {
        left = null;
        work.execute(() -> {
            String problem = null;
            try {
                Device d = p.paired() ? hub.device(p.id()) : null;
                if (hub.peer() != null) hub.disconnect();
                if (d != null) {
                    hub.connect(d, p.address(), p.port());
                } else if (hub.pair(p.address(), p.port())) {
                    forgotten = null;
                } else {
                    problem = tr("Соединение не подтверждено на одном из устройств.");
                }
            } catch (RefusedException e) {
                if (!e.busy) forgotten = p.id();
                problem = e.busy ? tr("Телефон сейчас занят другим компьютером.") : tr("Телефон больше не помнит этот компьютер. Нажмите «Соединить» ещё раз.");
            } catch (IOException | RuntimeException e) {
                AppLog.warn("Phone does not connect: " + e);
                problem = tr("Не удалось соединиться. Проверьте, что OptiCore открыт на телефоне, а оба устройства в одной сети.");
            }
            String text = problem;
            Platform.runLater(() -> result.accept(text));
            changed();
        });
    }

    /** "192.168.1.5" typed by hand; null when it is not an address. */
    static Phone typed(String address) {
        String a = address.strip();
        if (!a.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return null;
        try {
            return new Phone("", a, InetAddress.getByName(a).getHostAddress(), Hub.PORT, false);
        } catch (IOException e) {
            return null;
        }
    }

    void disconnect() {
        Device d = hub.peer();
        if (d != null) left = d.id();
        hub.disconnect();
    }

    void forget(String id) {
        Device d = hub.device(id);
        if (d != null) hub.forget(d);
    }

    // ---------- files ----------

    void send(List<File> files) {
        work.execute(() -> {
            try {
                hub.send(FileSource.of(files.stream().map(File::toPath).toList()));
            } catch (IOException e) {
                AppLog.error("Files are not read", e);
            }
        });
    }

    // ---------- news from the network ----------

    /** Grows with every change; many changes in a short time count as one. */
    ReadOnlyIntegerProperty changesProperty() {
        return changes.getReadOnlyProperty();
    }

    private void changed() {
        if (telling.compareAndSet(false, true)) work.schedule(() -> {
            telling.set(false);
            Platform.runLater(() -> changes.set(changes.get() + 1));
        }, 150, TimeUnit.MILLISECONDS);
    }

    /** One notice for everything that came together. */
    private void announce() {
        if (fresh.get() == 0 || hub.busy()) return;
        int n = fresh.getAndSet(0);
        Background.notice(tr("Файлы с телефона"), tr("Получено файлов: {0}", n));
    }

    private final class FromHub implements Hub.Events {

        @Override
        public void changed() {
            TransferTool.this.changed();
        }

        @Override
        public void received(Transfer t) {
            fresh.incrementAndGet();
        }

        @Override
        public void text(String text, boolean shared) {
            String line = text.strip().replaceAll("\\s+", " ");
            lastText = line.length() > 60 ? line.substring(0, 60) + "…" : line;
            boolean open = shared && ctx.settings().transfer.openLinks && isLink(text.strip());
            Platform.runLater(() -> {
                ClipboardContent c = new ClipboardContent();
                c.putString(text);
                Clipboard.getSystemClipboard().setContent(c);
                keeper.accept(text);
                if (open) Desktop.openLink(text.strip());
                else Background.notice(tr("Текст с телефона скопирован"), lastText);
            });
            TransferTool.this.changed();
        }

        @Override
        public CompletableFuture<Boolean> confirm(String name, String code) {
            CompletableFuture<Boolean> answer = new CompletableFuture<>();
            Platform.runLater(() -> {
                dialog = new CodeDialog(name, code, answer);
                dialog.show();
            });
            return answer;
        }

        @Override
        public void confirmed(boolean paired) {
            Platform.runLater(() -> {
                if (dialog != null) dialog.close();
                dialog = null;
            });
        }
    }
}
