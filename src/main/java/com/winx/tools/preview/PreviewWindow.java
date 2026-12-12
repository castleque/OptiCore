package com.winx.tools.preview;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Format;
import com.winx.tools.preview.logic.FileKind;
import com.winx.ui.Desktop;
import com.winx.ui.Logo;
import com.winx.ui.Theme;
import com.winx.ui.WindowChrome;
import javafx.application.Platform;
import javafx.geometry.Dimension2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.winx.core.L.tr;

/**
 * The quick look window: one file at a time, arrows go to the next one in the folder. Only reads files.
 * UI thread only.
 */
public final class PreviewWindow {

    /** What a file turned into: how it looks, what is written below, and how to let it go. */
    record Shown(Node node, String info, Dimension2D size, Runnable close) {
        Shown(Node node, String info) {
            this(node, info, null, () -> { });
        }
    }

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final double BAR = 44;

    private final PreviewLoader loader;
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "preview-load");
        t.setDaemon(true);
        return t;
    });
    private final StackPane center = new StackPane();
    private final Label name = new Label();
    private final Label info = new Label();
    private final Label place = new Label();
    private final Button back = new Button("[ ← ]");
    private final Button next = new Button("[ → ]");
    final BorderPane root = new BorderPane();

    private Stage stage;
    private List<Path> files = List.of();
    private Path file;
    private Shown shown;
    private int generation;

    public PreviewWindow(AppContext ctx) {
        loader = new PreviewLoader(ctx);
        Button open = new Button(tr("[ ОТКРЫТЬ ]"));
        open.getStyleClass().add("primary");
        open.setOnAction(e -> openFile());
        Button folder = new Button(tr("[ В ПАПКЕ ]"));
        folder.setOnAction(e -> {
            Desktop.showFile(file);
            close();
        });
        back.setOnAction(e -> step(-1));
        next.setOnAction(e -> step(1));
        name.getStyleClass().addAll("bright", "file-name");
        name.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        name.setMinWidth(60);
        info.getStyleClass().addAll("muted", "small");
        info.setMinWidth(0);
        place.getStyleClass().addAll("muted", "small");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(10, name, info, gap, place, back, next, folder, open);
        for (Node n : List.of(place, back, next, folder, open)) ((Region) n).setMinWidth(Region.USE_PREF_SIZE);
        // keys belong to the window: no button catches Space or Enter
        for (Button b : List.of(back, next, folder, open)) b.setFocusTraversable(false);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setMinHeight(BAR);
        bar.getStyleClass().add("preview-bar");
        center.getStyleClass().add("preview");
        center.setMinSize(0, 0);
        root.setCenter(center);
        root.setBottom(bar);
    }

    /** @param around the other files of the folder in their order; contains {@code p} */
    public void open(Path p, List<Path> around) {
        files = around;
        boolean first = stage == null;
        if (first) createStage();
        show(p);
        if (!stage.isShowing()) {
            fit(new Dimension2D(900, 680));
            stage.show();
            WindowChrome.match(stage);
        }
        stage.toFront();
        takeKeyboard();
    }

    public boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    public boolean isFocused() {
        return isShowing() && stage.isFocused();
    }

    public Path file() {
        return file;
    }

    public void close() {
        if (stage != null) stage.hide();
        letGo();
    }

    private void createStage() {
        stage = new Stage();
        stage.getIcons().addAll(Logo.icon(16), Logo.icon(32), Logo.icon(48));
        stage.setMinWidth(560);
        stage.setMinHeight(320);
        Scene scene = new Scene(root);
        Theme.apply(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        stage.setScene(scene);
        stage.setOnHidden(e -> letGo());
    }

    private void key(KeyEvent e) {
        switch (e.getCode()) {
            case ESCAPE -> close();
            case LEFT, UP, PAGE_UP -> {
                if (e.getCode() != javafx.scene.input.KeyCode.LEFT && scrolls()) return;
                step(-1);
            }
            case RIGHT, DOWN, PAGE_DOWN -> {
                if (e.getCode() != javafx.scene.input.KeyCode.RIGHT && scrolls()) return;
                step(1);
            }
            case ENTER -> openFile();
            case SPACE -> { } // closes by the key the user chose, see PreviewTool
            default -> {
                return;
            }
        }
        e.consume();
    }

    /** Long things are scrolled with up and down, the rest goes to another file. */
    private boolean scrolls() {
        return shown != null && !(FileKind.of(file) == FileKind.IMAGE || FileKind.of(file) == FileKind.MEDIA);
    }

    private void step(int by) {
        int i = files.indexOf(file) + by;
        if (files.contains(file) && i >= 0 && i < files.size()) show(files.get(i));
    }

    private void openFile() {
        int code = com.sun.jna.platform.win32.Shell32.INSTANCE.ShellExecute(null, "open", file.toString(), null, null, WinUser.SW_SHOWNORMAL).intValue();
        if (code > 32) close();
        else AppLog.warn("ShellExecute " + code + " for " + FileKind.extension(file));
    }

    void show(Path p) {
        letGo();
        file = p;
        int g = ++generation;
        Path n = p.getFileName() == null ? p : p.getFileName();
        name.setText(n.toString());
        info.setText(facts(p));
        int i = files.indexOf(p);
        place.setText(files.size() > 1 ? (i + 1) + " / " + files.size() : "");
        back.setDisable(i <= 0);
        next.setDisable(i < 0 || i >= files.size() - 1);
        if (stage != null) stage.setTitle(n + " · OptiCore");
        center.getChildren().setAll(message(tr("Открываю…")));
        work.execute(() -> {
            if (g != generation) return; // the arrows went further
            PreviewLoader.Ready ready;
            try {
                ready = loader.load(p);
            } catch (Exception | Error e) {
                AppLog.warn("Quick look: " + FileKind.extension(p) + ": " + e);
                ready = () -> new Shown(message(tr("Не удалось показать этот файл: он повреждён, защищён паролем или занят другой программой.")), "");
            }
            PreviewLoader.Ready r = ready;
            Platform.runLater(() -> {
                Shown s;
                try {
                    s = r.show();
                } catch (RuntimeException e) {
                    AppLog.error("Quick look", e);
                    s = new Shown(message(tr("Не удалось показать этот файл: он повреждён, защищён паролем или занят другой программой.")), "");
                }
                if (g != generation) {
                    s.close().run();
                    return;
                }
                shown = s;
                center.getChildren().setAll(s.node());
                if (!s.info().isEmpty()) info.setText(facts(p) + "  ·  " + s.info());
                if (s.size() != null) fit(s.size());
            });
        });
    }

    private void letGo() {
        generation++;
        if (shown != null) shown.close().run();
        shown = null;
        center.getChildren().clear();
    }

    static Label message(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("secondary");
        l.setWrapText(true);
        l.setMaxWidth(460);
        l.setAlignment(Pos.CENTER);
        l.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        return l;
    }

    private static String facts(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
            String when = WHEN.format(a.lastModifiedTime().toInstant().atZone(ZoneId.systemDefault()));
            return a.isDirectory() ? when : Format.bytes(a.size()) + "  ·  " + when;
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** The window takes the shape of the picture, up to most of the screen, and stays where its middle was. */
    private void fit(Dimension2D content) {
        if (stage == null || stage.isMaximized() || stage.isFullScreen()) return;
        boolean was = stage.isShowing();
        Rectangle2D screen = was ? Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()).stream()
                .findFirst().orElse(Screen.getPrimary()).getVisualBounds() : screenWithMouse();
        double maxW = screen.getWidth() * 0.8;
        double maxH = screen.getHeight() * 0.85 - BAR - 32;
        double k = Math.min(1, Math.min(maxW / content.getWidth(), maxH / content.getHeight()));
        double w = Math.max(stage.getMinWidth(), content.getWidth() * k + 18);
        double h = Math.max(stage.getMinHeight(), content.getHeight() * k + BAR + 42);
        double cx = was ? stage.getX() + stage.getWidth() / 2 : screen.getMinX() + screen.getWidth() / 2;
        double cy = was ? stage.getY() + stage.getHeight() / 2 : screen.getMinY() + screen.getHeight() / 2;
        stage.setWidth(w);
        stage.setHeight(h);
        stage.setX(Math.max(screen.getMinX(), Math.min(screen.getMaxX() - w, cx - w / 2)));
        stage.setY(Math.max(screen.getMinY(), Math.min(screen.getMaxY() - h, cy - h / 2)));
    }

    private static Rectangle2D screenWithMouse() {
        try {
            var p = new javafx.scene.robot.Robot().getMousePosition();
            return Screen.getScreensForRectangle(p.getX(), p.getY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        } catch (RuntimeException e) {
            return Screen.getPrimary().getVisualBounds();
        }
    }

    /** Windows does not let a background program take the keyboard unless it joins the window in front. */
    private void takeKeyboard() {
        try {
            User32 u = User32.INSTANCE;
            WinDef.HWND mine = u.FindWindow(null, stage.getTitle());
            WinDef.HWND front = u.GetForegroundWindow();
            if (mine == null || mine.equals(front)) return;
            WinDef.DWORD me = new WinDef.DWORD(com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentThreadId());
            WinDef.DWORD other = new WinDef.DWORD(front == null ? 0 : u.GetWindowThreadProcessId(front, null));
            boolean joined = front != null && u.AttachThreadInput(me, other, true);
            u.BringWindowToTop(mine);
            u.SetForegroundWindow(mine);
            if (joined) u.AttachThreadInput(me, other, false);
        } catch (RuntimeException | Error e) {
            AppLog.warn("Quick look has no keyboard: " + e.getMessage());
        }
        stage.requestFocus();
        center.requestFocus();
    }
}
