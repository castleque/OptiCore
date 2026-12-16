package com.winx.tools.clipboard;

import com.winx.tools.vault.VaultSession;
import javafx.animation.PauseTransition;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Background;
import com.winx.core.Hotkey;
import com.winx.core.NativeLoop;
import com.winx.core.Settings;
import com.winx.tools.OverviewCard;
import com.winx.tools.ResidentTool;
import com.winx.tools.clipboard.logic.Clip;
import com.winx.tools.clipboard.logic.ClipStore;
import com.winx.tools.clipboard.logic.WinClipboard;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.input.ClipboardContent;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** Clipboard with a long history sorted into tabs; a key combination opens it over any program. */
public final class ClipboardTool implements ResidentTool {

    private static final int HOTKEY_ID = 20;

    private final AppContext ctx;
    /** Everything that changes the history or waits for the clipboard runs here. */
    private final ScheduledExecutorService work = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "clipboard");
        t.setDaemon(true);
        return t;
    });
    private final ReadOnlyIntegerWrapper changes = new ReadOnlyIntegerWrapper();
    private final ReadOnlyBooleanWrapper keyTaken = new ReadOnlyBooleanWrapper();
    private volatile ClipStore store;
    private ClipboardPopup popup;
    private boolean cleaning;
    private VaultSession vault;
    /** A secret of «Сейф» just put into the clipboard: not kept in the history. */
    private volatile String secret;

    public ClipboardTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "clipboard"; }
    @Override public String title() { return tr("БУФЕР ОБМЕНА"); }
    @Override public String screenTitle() { return tr("История буфера обмена"); }
    @Override public String description() { return tr("Помнит всё, что вы копировали, и раскладывает по вкладкам. В «Сейфе» под паролем хранятся пароли, карты и важные заметки."); }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        open();
        return new ClipboardView(ctx, this);
    }

    @Override
    public OverviewCard overviewCard() {
        Settings.Clipboard s = ctx.settings().clipboard;
        ClipStore h = store;
        return new OverviewCard(List.of(tr("Текст, ссылки, код, картинки и файлы с поиском."),
                !s.enabled ? tr("Выключен") : h == null ? tr("Включён · клавиша {0}", s.key) : tr("Записей: {0} · клавиша {1}", h.all().size(), s.key)),
                s.enabled ? tr("ОТКРЫТЬ") : tr("ВКЛЮЧИТЬ"));
    }

    @Override
    public void begin() {
        if (ctx.settings().clipboard.enabled) apply();
    }

    /** Makes the saved switch and key work. */
    void apply() {
        Settings.Clipboard s = ctx.settings().clipboard;
        Background.set(id(), s.enabled);
        if (s.enabled) {
            open();
            NativeLoop.shared().clipboard(id(), () -> work.schedule(this::take, 60, TimeUnit.MILLISECONDS));
            NativeLoop.shared().hotkey(HOTKEY_ID, Hotkey.parse(s.key), this::pressed)
                    .thenAccept(ok -> Platform.runLater(() -> keyTaken.set(!ok)));
            if (!cleaning) {
                cleaning = true;
                work.scheduleWithFixedDelay(this::forgetOld, 1, 6 * 60, TimeUnit.MINUTES);
            }
        } else if (NativeLoop.started()) {
            NativeLoop.shared().clipboard(id(), null);
            NativeLoop.shared().hotkey(HOTKEY_ID, null, null);
            keyTaken.set(false);
        }
    }

    /** Opens the saved history in the background: decrypting it may take a moment. */
    private void open() {
        work.execute(() -> {
            if (store != null) return;
            try {
                store = new ClipStore(ctx.paths().dataDir().resolve("clipboard"));
                changed();
            } catch (IOException | RuntimeException | Error e) {
                AppLog.error("Clipboard history does not open", e);
            }
        });
    }

    /** Takes what has just been copied. Called each time the clipboard changes. */
    private void take() {
        ClipStore h = store;
        if (h == null || !ctx.settings().clipboard.enabled) return;
        try {
            WinClipboard.Content c = WinClipboard.read();
            if (c == null) return;
            String skip = secret;
            if (skip != null && skip.equals(c.text())) return;
            Clip added = c.text() != null ? h.addText(c.text()) : c.files() != null ? h.addFiles(c.files()) : h.addImage(c.png(), c.width(), c.height());
            if (added != null) changed();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | Error e) {
            AppLog.error("Clipboard is not read", e);
        }
    }

    /** A text OptiCore itself put into the clipboard: from the phone. */
    public void keep(String text) {
        if (ctx.settings().clipboard.enabled) change(h -> h.addText(text));
    }

    private void forgetOld() {
        int days = ctx.settings().clipboard.keepDays;
        if (store != null && days > 0 && store.forget(days) > 0) changed();
    }

    private void changed() {
        Platform.runLater(() -> changes.set(changes.get() + 1));
    }

    /** Grows with every change of the history. */
    ReadOnlyIntegerProperty changesProperty() {
        return changes.getReadOnlyProperty();
    }

    /** Another program already uses the combination. */
    ReadOnlyBooleanProperty keyTakenProperty() {
        return keyTaken.getReadOnlyProperty();
    }

    List<Clip> clips() {
        ClipStore h = store;
        return h == null ? List.of() : h.all();
    }

    byte[] picture(Clip c) {
        return store.picture(c.id());
    }

    void change(Consumer<ClipStore> what) {
        work.execute(() -> {
            if (store == null) return;
            what.accept(store);
            changed();
        });
    }

    /** Puts it into the clipboard of Windows again. @return false when its picture or files are gone */
    boolean copy(Clip c) {
        ClipboardContent content = new ClipboardContent();
        if (c.text() != null) {
            content.putString(c.text());
        } else if (c.files() != null) {
            List<File> there = c.files().stream().map(File::new).filter(File::exists).toList();
            if (there.isEmpty()) return false;
            content.putFiles(there);
        } else {
            byte[] png = picture(c);
            if (png == null) return false;
            content.putImage(new Image(new ByteArrayInputStream(png)));
        }
        boolean ok = javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        if (ok) change(h -> h.touch(c.id()));
        return ok;
    }

    /** «Сейф» of this run of OptiCore; it stays open while the user looks at other tools. */
    VaultSession vault() {
        if (vault == null) vault = new VaultSession(ctx.paths().dataDir().resolve("vault").resolve("vault.db"));
        return vault;
    }

    /** Puts a secret into the clipboard without keeping it, and takes it out after 30 seconds. */
    void copySecret(String text) {
        secret = text;
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        PauseTransition later = new PauseTransition(javafx.util.Duration.seconds(30));
        later.setOnFinished(e -> {
            javafx.scene.input.Clipboard cb = javafx.scene.input.Clipboard.getSystemClipboard();
            if (text.equals(cb.getString())) cb.clear();
            if (text.equals(secret)) secret = null;
        });
        later.play();
    }

    /** Copies and presses Ctrl+V in the program the user came from. */
    void paste(Clip c, WinDef.HWND target) {
        if (!copy(c)) return;
        work.execute(() -> {
            try {
                WinClipboard.pasteInto(target);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException | Error e) {
                AppLog.error("Not pasted", e);
            }
        });
    }

    private void pressed() {
        WinDef.HWND front = User32.INSTANCE.GetForegroundWindow();
        Platform.runLater(() -> {
            if (popup == null) popup = new ClipboardPopup(this);
            popup.toggle(front);
        });
    }
}
