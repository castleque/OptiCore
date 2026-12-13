package com.winx.tools.preview;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Background;
import com.winx.core.Hotkey;
import com.winx.core.NativeLoop;
import com.winx.tools.OverviewCard;
import com.winx.tools.ResidentTool;
import com.winx.tools.preview.logic.ExplorerSelection;
import javafx.application.Platform;
import javafx.scene.Node;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.winx.core.L.tr;

/** Quick look: select a file in Explorer, press the key, see what is inside without opening a program. */
public final class PreviewTool implements ResidentTool {

    private final AppContext ctx;
    private PreviewWindow window;

    public PreviewTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "preview"; }
    @Override public String title() { return tr("ПРОСМОТР"); }
    @Override public String screenTitle() { return tr("Быстрый просмотр файлов"); }
    @Override public String description() { return tr("Выделите файл в Проводнике или на рабочем столе и нажмите клавишу — увидите, что внутри, не открывая программу."); }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new PreviewView(ctx, this);
    }

    @Override
    public OverviewCard overviewCard() {
        boolean on = ctx.settings().preview.enabled;
        return new OverviewCard(List.of(tr("Фото, PDF, Office, музыка, видео, архивы, код."),
                on ? tr("Включён · клавиша {0}", ctx.settings().preview.key) : tr("Выключен")), on ? tr("НАСТРОИТЬ") : tr("ВКЛЮЧИТЬ"));
    }

    @Override
    public void begin() {
        if (ctx.settings().preview.enabled) apply();
    }

    /** Makes the saved switch and key work. */
    void apply() {
        boolean on = ctx.settings().preview.enabled;
        Background.set(id(), on);
        if (on) NativeLoop.shared().watch(Hotkey.parse(ctx.settings().preview.key), this::pressed);
        else if (window != null || NativeLoop.started()) NativeLoop.shared().watch(null, null);
    }

    PreviewWindow window() {
        if (window == null) window = new PreviewWindow(ctx);
        return window;
    }

    /** The key was pressed somewhere in Windows; called on the thread of {@link NativeLoop}. */
    private void pressed() {
        Platform.runLater(() -> {
            if (window != null && window.isFocused()) {
                if (!window.typing()) window.close();
                return;
            }
            if (!ExplorerSelection.inFront()) return;
            var asked = ExplorerSelection.read();
            Thread t = new Thread(() -> {
                try {
                    ExplorerSelection.Found f = asked.get(3, TimeUnit.SECONDS);
                    if (f != null) Platform.runLater(() -> look(f.selected(), f.files()));
                } catch (TimeoutException | ExecutionException e) {
                    AppLog.warn("Explorer did not answer: " + e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, "preview-ask");
            t.setDaemon(true);
            t.start();
        });
    }

    /** The same file again closes the window. */
    private void look(Path file, List<Path> around) {
        if (window().isShowing() && file.equals(window.file())) window.close();
        else window.open(file, around);
    }
}
