package com.winx.tools.preview;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.winx.core.AppLog;
import com.winx.tools.preview.logic.EdgePage;
import com.winx.tools.preview.logic.HtmlFile;
import com.winx.tools.preview.logic.TextFile;
import com.winx.ui.Desktop;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Dimension2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Path;

import static com.winx.core.L.tr;

/**
 * A web page as a browser shows it, with its code one click away. Scripts wait for the user: looking at
 * a downloaded page must not run anything. Links of the internet open in the real browser.
 */
final class HtmlView extends BorderPane implements EdgePage.Owner {

    private static final Dimension2D SIZE = new Dimension2D(1240, 800);

    private final HtmlFile file;
    private final Path memory;
    private final PreviewLoader.Ready code;
    /** The window of the engine lies over this place. */
    private final StackPane place = new StackPane(PreviewWindow.message(tr("Открываю…")));
    private final Button asPage = button(tr("[ СТРАНИЦА ]"));
    private final Button asCode = button(tr("[ КОД ]"));
    private final Button run = button(tr("[ ВКЛЮЧИТЬ СКРИПТЫ ]"));
    private final Label note = new Label();
    private final InvalidationListener fit = o -> fit();
    private final InvalidationListener moved = o -> moved();
    private final EventHandler<MouseEvent> back = e -> takeKeys();
    private PreviewWindow.Shown codeShown;
    private EdgePage page;
    private Stage stage;
    private WinDef.HWND window;
    private boolean inside;
    private boolean stopped;

    static PreviewLoader.Ready load(Path p, PreviewLoader.Ready code, Path memory) throws IOException {
        boolean scripts = HtmlFile.hasScripts(TextFile.read(p).lines());
        boolean engine = EdgePage.engine() != null;
        HtmlFile file = new HtmlFile(p);
        return () -> {
            HtmlView v = new HtmlView(file, code, scripts, memory, engine);
            return new PreviewWindow.Shown(v, "HTML", SIZE, v::stop);
        };
    }

    private HtmlView(HtmlFile file, PreviewLoader.Ready code, boolean hasScripts, Path memory, boolean engine) {
        this.file = file;
        this.code = code;
        this.memory = memory;
        place.setMinSize(0, 0);
        asPage.setOnAction(e -> page());
        asCode.setOnAction(e -> code());
        note.getStyleClass().addAll("muted", "small");
        note.setMinWidth(0);
        run.setOnAction(e -> {
            page.scripts(true);
            note.setText("");
            run.setVisible(false);
            page();
            page.go(file.address());
        });
        run.setVisible(false);
        run.managedProperty().bind(run.visibleProperty());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(8, asPage, asCode, gap, note, run);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("html-bar");
        setTop(bar);
        if (!engine) {
            failed("no WebView2");
            return;
        }
        if (hasScripts) {
            note.setText(tr("Скрипты выключены: страница может выглядеть не полностью"));
            run.setVisible(true);
            run.setDisable(true); // until there is a page
        }
        page();
        sceneProperty().addListener(o -> Platform.runLater(this::open));
    }

    private static Button button(String text) {
        Button b = new Button(text);
        b.setFocusTraversable(false);
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    // ---------- the window of the engine ----------

    private void open() {
        Scene s = getScene();
        if (stopped || page != null || asPage.isDisabled() || s == null || !(s.getWindow() instanceof Stage w) || !w.isShowing()) return;
        stage = w;
        window = User32.INSTANCE.FindWindow(null, w.getTitle());
        if (window == null) {
            failed("no window");
            return;
        }
        s.addEventFilter(MouseEvent.MOUSE_PRESSED, back);
        place.layoutBoundsProperty().addListener(fit);
        place.localToSceneTransformProperty().addListener(fit);
        stage.outputScaleXProperty().addListener(fit);
        stage.xProperty().addListener(moved);
        stage.yProperty().addListener(moved);
        EdgePage p = EdgePage.open(window, memory, this);
        if (!asPage.isDisabled()) page = p; // else it has failed already
    }

    private void fit() {
        if (page == null || stopped) return;
        Bounds b = place.localToScene(place.getLayoutBounds());
        double k = stage.getOutputScaleX();
        int x = (int) Math.round(b.getMinX() * k);
        int y = (int) Math.round(b.getMinY() * k);
        page.place(x, y, (int) Math.round(b.getMaxX() * k) - x, (int) Math.round(b.getMaxY() * k) - y);
    }

    private void moved() {
        if (page != null && !stopped) page.moved();
    }

    /** A click outside the page: keys are for the window again. */
    private void takeKeys() {
        if (inside && window != null) User32.INSTANCE.SetFocus(window);
    }

    /** The user clicked into the page: Space and arrows belong to it, not to the quick look. */
    boolean typing() {
        return inside;
    }

    @Override
    public void ready(EdgePage p) {
        page = p;
        fit();
        p.visible(getCenter() == place);
        run.setDisable(false);
        p.go(file.address());
    }

    @Override
    public boolean mayGo(String address, boolean byUser) {
        if (address.startsWith("about:")) return true;
        HtmlFile.Link what = file.link(address);
        if (what == HtmlFile.Link.BROWSER && byUser) Platform.runLater(() -> Desktop.openLink(address));
        // a page that sends itself to a site stays where it is: without the address on the screen it could pass for anything
        return what == HtmlFile.Link.INSIDE;
    }

    /** No engine in Windows or the page has crashed: the code is still there to look at. */
    @Override
    public void failed(String why) {
        AppLog.warn("Page is not shown: " + why);
        if (page != null) page.close();
        page = null;
        inside = false;
        asPage.setDisable(true);
        run.setVisible(false);
        note.setText(tr("Страницу показать не удалось: нужен Microsoft Edge WebView2. Кнопка «Открыть» покажет её в браузере"));
        code();
    }

    @Override
    public void escape() {
        Platform.runLater(() -> {
            if (!stopped && stage != null) stage.hide();
        });
    }

    @Override
    public void focus(boolean in) {
        inside = in;
    }

    // ---------- page or code ----------

    private void page() {
        if (page != null) page.visible(true);
        show(place, asPage, asCode);
    }

    private void code() {
        takeKeys();
        if (page != null) page.visible(false);
        if (codeShown == null) codeShown = code.show();
        show(codeShown.node(), asCode, asPage);
    }

    private void show(Node n, Button now, Button other) {
        setCenter(n);
        other.getStyleClass().remove("primary");
        if (!now.getStyleClass().contains("primary")) now.getStyleClass().add("primary");
        Platform.runLater(n::requestFocus);
    }

    /** Sound and scripts must not go on behind the closed window. */
    private void stop() {
        if (stopped) return;
        takeKeys();
        stopped = true;
        if (page != null) page.close();
        if (stage != null) {
            stage.getScene().removeEventFilter(MouseEvent.MOUSE_PRESSED, back);
            stage.outputScaleXProperty().removeListener(fit);
            stage.xProperty().removeListener(moved);
            stage.yProperty().removeListener(moved);
        }
        file.close();
        if (codeShown != null) codeShown.close().run();
    }
}
