package com.winx.tools.preview;

import com.winx.core.AppLog;
import com.winx.tools.preview.logic.HtmlFile;
import com.winx.tools.preview.logic.TextFile;
import com.winx.ui.Desktop;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Dimension2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.events.Event;
import org.w3c.dom.events.EventTarget;

import java.io.IOException;
import java.nio.file.Path;

import static com.winx.core.L.tr;

/**
 * A web page as a browser shows it, with its code one click away. Scripts wait for the user: looking at
 * a downloaded page must not run anything. Links of the internet open in the real browser.
 */
final class HtmlView extends BorderPane {

    private static final Dimension2D SIZE = new Dimension2D(1240, 800);

    private final HtmlFile file;
    private final WebView web = new WebView();
    private final WebEngine engine = web.getEngine();
    private final PreviewLoader.Ready code;
    private final Button asPage = button(tr("[ СТРАНИЦА ]"));
    private final Button asCode = button(tr("[ КОД ]"));
    private PreviewWindow.Shown codeShown;

    static PreviewLoader.Ready load(Path p, PreviewLoader.Ready code, Path memory) throws IOException {
        boolean scripts = HtmlFile.hasScripts(TextFile.read(p).lines());
        HtmlFile file = new HtmlFile(p);
        return () -> {
            HtmlView v = new HtmlView(file, code, scripts, memory);
            return new PreviewWindow.Shown(v, "HTML", SIZE, v::stop);
        };
    }

    private HtmlView(HtmlFile file, PreviewLoader.Ready code, boolean scripts, Path memory) {
        this.file = file;
        this.code = code;
        engine.setJavaScriptEnabled(false);
        engine.setUserDataDirectory(memory.toFile());
        engine.setCreatePopupHandler(f -> null);
        web.setContextMenuEnabled(false);
        web.setMinSize(0, 0);

        asPage.setOnAction(e -> page());
        asCode.setOnAction(e -> code());
        Label note = new Label(tr("Скрипты выключены: страница может выглядеть не полностью"));
        note.getStyleClass().addAll("muted", "small");
        note.setMinWidth(0);
        Button run = button(tr("[ ВКЛЮЧИТЬ СКРИПТЫ ]"));
        run.setOnAction(e -> {
            engine.setJavaScriptEnabled(true);
            note.setVisible(false);
            run.setVisible(false);
            page();
            open();
        });
        note.setVisible(scripts);
        run.setVisible(scripts);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(8, asPage, asCode, gap, note, run);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("html-bar");
        setTop(bar);

        engine.getLoadWorker().stateProperty().addListener((o, a, s) -> {
            if (s == Worker.State.SUCCEEDED) links(engine.getDocument());
            if (s == Worker.State.FAILED) {
                AppLog.warn("Page is not shown: " + engine.getLoadWorker().getException());
                code();
            }
        });
        // a page may send itself to a site: without the address on the screen it could pass for anything
        engine.locationProperty().addListener((o, a, to) -> {
            if (to == null || to.isEmpty() || to.startsWith("about:") || file.own(to)) return;
            Platform.runLater(() -> {
                stop();
                code();
            });
        });
        page();
        open();
    }

    private static Button button(String text) {
        Button b = new Button(text);
        b.setFocusTraversable(false);
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    private void open() {
        engine.load(file.address());
    }

    private void page() {
        show(web, asPage, asCode);
    }

    private void code() {
        if (codeShown == null) codeShown = code.show();
        show(codeShown.node(), asCode, asPage);
    }

    private void show(Node n, Button now, Button other) {
        setCenter(n);
        other.getStyleClass().remove("primary");
        if (!now.getStyleClass().contains("primary")) now.getStyleClass().add("primary");
        Platform.runLater(n::requestFocus); // arrows scroll at once
    }

    private void links(Document d) {
        if (d == null) return;
        ((EventTarget) d).addEventListener("click", this::clicked, true);
        ((EventTarget) d).addEventListener("submit", Event::preventDefault, true); // nothing is sent from a quick look
    }

    private void clicked(Event e) {
        for (org.w3c.dom.Node n = (org.w3c.dom.Node) e.getTarget(); n != null; n = n.getParentNode()) {
            if (!(n instanceof Element x) || !x.hasAttribute("href")) continue;
            String target;
            try {
                String from = file.own(engine.getLocation()) ? engine.getLocation() : file.address();
                String href = x.getAttribute("href").strip();
                target = href.startsWith("#") ? from.replaceFirst("#.*", "") + href : java.net.URI.create(from).resolve(href.replace(" ", "%20")).toString();
            } catch (IllegalArgumentException bad) {
                target = null;
            }
            HtmlFile.Link what = file.link(target);
            if (what != HtmlFile.Link.INSIDE) e.preventDefault();
            if (what == HtmlFile.Link.BROWSER) {
                String address = target;
                Platform.runLater(() -> Desktop.openLink(address));
            }
            return;
        }
    }

    /** Sound and scripts must not go on behind the closed window. */
    private void stop() {
        engine.getLoadWorker().cancel();
        engine.setJavaScriptEnabled(false);
        engine.loadContent("");
        file.close();
        if (codeShown != null) codeShown.close().run();
    }
}
