package com.winx.ui;

import com.winx.AppContext;
import com.winx.core.Background;
import com.winx.core.Settings;
import com.winx.tools.Tool;
import com.winx.tools.ToolRegistry;
import com.winx.ui.components.ViewHeader;
import com.winx.ui.components.WinxDialog;
import com.winx.update.Installer;
import com.winx.update.Updater;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * The main window: sidebar on the left, the current screen in the middle, the status
 * bar at the bottom, plus optional overlays (boot sequence, scanlines).
 */
public final class MainWindow {

    public static final String OVERVIEW = "overview";
    public static final String UPDATE = Installer.SCREEN;
    public static final String LOG = "log";
    public static final String SETTINGS = "settings";

    private static final String VERSION = News.versionLabel();
    private static final double MIN_WIDTH = 960;
    private static final double MIN_HEIGHT = 620;
    /** Smallest layout the screens still fit when zoomed in; below it the window scrolls sideways. */
    private static final double ZOOM_MIN_WIDTH = 880;
    /** Views scroll vertically on their own, so the status bar stays visible down to this height. */
    private static final double ZOOM_MIN_HEIGHT = 420;
    private static final KeyCode[] DIGITS = {KeyCode.DIGIT1, KeyCode.DIGIT2, KeyCode.DIGIT3, KeyCode.DIGIT4, KeyCode.DIGIT5};

    private final Stage stage;
    private final AppContext ctx;
    private final ToolRegistry tools;
    private final StackPane center = new StackPane();
    private final StackPane root = new StackPane();
    private final Pane scanlines = new Pane();
    private final Map<String, Node> views = new HashMap<>();
    private final Sidebar sidebar;
    private final StatusBar statusBar;
    private final Updater updater = new Updater();
    private final Installer installer = new Installer();
    private OverviewView overview;

    /** Puts the window together: the menu from the list of tools, the screens and the status bar. */
    public MainWindow(Stage stage, AppContext ctx, ToolRegistry tools) {
        this.stage = stage;
        this.ctx = ctx;
        this.tools = tools;
        com.winx.core.MemoryTrim.watch(stage);

        List<Sidebar.Entry> main = new ArrayList<>();
        main.add(new Sidebar.Entry(OVERVIEW, tr("ОБЗОР"), "Ctrl+1"));
        int key = 2;
        for (com.winx.tools.ToolSection section : com.winx.tools.ToolSection.values()) {
            List<Tool> inSection = tools.in(section);
            if (inSection.isEmpty()) continue;
            main.add(Sidebar.Entry.section(section.name(), section.title()));
            for (Tool t : inSection) {
                boolean hasKey = t.primary() && key <= DIGITS.length;
                main.add(new Sidebar.Entry(t.id(), t.title(), hasKey ? "Ctrl+" + key : null));
                if (t.primary()) key++;
            }
        }
        List<Sidebar.Entry> secondary = List.of(
                new Sidebar.Entry(UPDATE, tr("ОБНОВЛЕНИЕ"), null),
                new Sidebar.Entry(LOG, tr("ЖУРНАЛ"), null),
                new Sidebar.Entry(SETTINGS, tr("НАСТРОЙКИ"), null));
        sidebar = new Sidebar(main, secondary, VERSION, this::show, ctx.settings().ui.foldedSections, ctx::saveSettings);

        updater.testVersions(() -> ctx.settings().ui.testVersions);
        updater.onChange(() -> Platform.runLater(() -> {
            var found = updater.release();
            sidebar.rename(UPDATE, found == null ? tr("ОБНОВЛЕНИЕ") : tr("ОБНОВЛЕНИЕ {0}", found.version()), found != null);
            if (overview != null) overview.showUpdate(found == null ? null : found.version());
        }));

        statusBar = new StatusBar(ctx.systemInfo(), ctx.admin(), ctx.settings().ui.statusBarRefreshSec);
        ctx.taskRunner().addListener(statusBar::onTaskChanged);

        BorderPane layout = new BorderPane();
        layout.setLeft(sidebar);
        layout.setCenter(center);
        layout.setBottom(statusBar);

        scanlines.getStyleClass().add("scanlines");
        scanlines.setMouseTransparent(true);
        root.getChildren().add(layout);
        setScanlines(ctx.settings().ui.scanlines);
    }

    /** Shows the window where it was closed the last time and starts the background parts. */
    public void show() {
        Scene scene = new Scene(UiScale.wrap(root, ZOOM_MIN_WIDTH, ZOOM_MIN_HEIGHT));
        UiScale.zoomProperty().addListener((o, a, z) -> {
            ctx.settings().ui.scale = z.doubleValue();
            ctx.saveSettings();
        });
        Theme.apply(scene);
        installShortcuts(scene);

        stage.setTitle("OptiCore");
        stage.getIcons().addAll(Logo.icon(16), Logo.icon(32), Logo.icon(48), Logo.icon(256));
        stage.setMinWidth(MIN_WIDTH);
        stage.setMinHeight(MIN_HEIGHT);
        restoreBounds();
        stage.setScene(scene);
        stage.iconifiedProperty().addListener((o, a, minimized) -> statusBar.setMinimized(minimized));
        stage.showingProperty().addListener((o, a, showing) -> statusBar.setMinimized(!showing));
        stage.setOnCloseRequest(e -> {
            saveBounds();
            if (Background.active() && !ctx.settings().trayExplained) {
                ctx.settings().trayExplained = true;
                ctx.saveSettings();
                Background.notice("OptiCore", tr("Продолжает работать рядом с часами. Выйти: правая кнопка мыши на значке."));
            }
        });

        sidebar.select(OVERVIEW);

        if (ctx.settings().ui.bootSequence) {
            BootSequence boot = new BootSequence(ctx.admin() ? "ADMIN" : "USER");
            root.getChildren().add(boot);
            scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, new javafx.event.EventHandler<>() {
                @Override
                public void handle(javafx.scene.input.KeyEvent e) {
                    boot.finish();
                    scene.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, this);
                }
            });
            stage.show();
            boot.play(statusBar::start);
        } else {
            stage.show();
            statusBar.start();
        }
        WindowChrome.match(stage);
        Theme.onChange(root, () -> WindowChrome.match(stage));
    }

    /** Opens a screen by tool id, e.g. "sorter" (used by "--open=sorter"). */
    public void openTool(String id) {
        sidebar.select(id);
    }

    /** Brings the window to the front (second launch of OptiCore, the icon near the clock). */
    public void activate() {
        if (stage.getScene() == null) show(); // started by Windows without a window
        if (stage.isIconified()) stage.setIconified(false);
        stage.show();
        stage.toFront();
        stage.requestFocus();
    }

    /** Looks for a new version now and then, if the user allows it. */
    public void startUpdateChecks() {
        installer.cleanUpLater();
        if (installer.kind() != Installer.Kind.SOURCE) updater.begin(() -> ctx.settings().ui.checkUpdates && ctx.taskRunner().current().isEmpty());
    }

    /** The program was started by an update: tells how it went. */
    public void updateFinished(boolean ok) {
        openTool(UPDATE);
        ((UpdateView) views.get(UPDATE)).finished(ok);
    }

    private boolean transferring() {
        return tools.find("transfer").map(t -> ((com.winx.tools.transfer.TransferTool) t).transferring()).orElse(false);
    }

    private void exit() {
        saveBounds();
        Platform.exit();
    }

    public void shutdown() {
        updater.close();
        statusBar.shutdown();
    }

    /** Switches the centre area to a screen, creating it on first use. */
    private void show(String id) {
        Node view = views.computeIfAbsent(id, this::createView);
        if (view == overview) {
            overview.refresh();
        }
        center.getChildren().setAll(view);
    }

    /** Creates a screen when it is opened for the first time. */
    private Node createView(String id) {
        return switch (id) {
            case OVERVIEW -> overview = new OverviewView(ctx, tools.all(), sidebar::select, updater.release() == null ? null : updater.release().version());
            case UPDATE -> new UpdateView(ctx, updater, installer, this::transferring, this::exit);
            case LOG -> new LogView(ctx);
            case SETTINGS -> new SettingsView(ctx, this::setScanlines, statusBar::setPeriodSec);
            default -> {
                Tool tool = tools.find(id).orElseThrow();
                Node body = tool.createView();
                VBox.setVgrow(body, Priority.ALWAYS);
                VBox screen = new VBox(16, new ViewHeader(tool.screenTitle(), tool.description()), body);
                screen.getStyleClass().add("content");
                yield screen;
            }
        };
    }

    private void setScanlines(boolean on) {
        root.getChildren().remove(scanlines);
        if (on) {
            root.getChildren().add(1, scanlines);
        }
    }

    private void installShortcuts(Scene scene) {
        List<String> order = new ArrayList<>();
        order.add(OVERVIEW);
        tools.all().stream().filter(Tool::primary).forEach(t -> order.add(t.id()));
        for (int i = 0; i < Math.min(order.size(), DIGITS.length); i++) {
            String id = order.get(i);
            scene.getAccelerators().put(new KeyCodeCombination(DIGITS[i], KeyCombination.SHORTCUT_DOWN), () -> sidebar.select(id));
        }
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.ESCAPE), this::confirmCancel);

        // interface zoom: Ctrl + / Ctrl - / Ctrl 0 and Ctrl + mouse wheel
        Runnable in = () -> UiScale.set(UiScale.get() + UiScale.STEP);
        Runnable out = () -> UiScale.set(UiScale.get() - UiScale.STEP);
        for (KeyCode k : List.of(KeyCode.EQUALS, KeyCode.PLUS, KeyCode.ADD)) {
            scene.getAccelerators().put(new KeyCodeCombination(k, KeyCombination.SHORTCUT_DOWN), in);
        }
        for (KeyCode k : List.of(KeyCode.MINUS, KeyCode.SUBTRACT)) {
            scene.getAccelerators().put(new KeyCodeCombination(k, KeyCombination.SHORTCUT_DOWN), out);
        }
        for (KeyCode k : List.of(KeyCode.DIGIT0, KeyCode.NUMPAD0)) {
            scene.getAccelerators().put(new KeyCodeCombination(k, KeyCombination.SHORTCUT_DOWN), () -> UiScale.set(1));
        }
        scene.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, e -> {
            if (!e.isShortcutDown() || e.getDeltaY() == 0) return;
            (e.getDeltaY() > 0 ? in : out).run();
            e.consume();
        });
    }

    private void confirmCancel() {
        ctx.taskRunner().current().ifPresent(task -> {
            boolean yes = WinxDialog.confirm(stage, tr("Отменить задачу"),
                    tr("Остановить «{0}»? Уже выполненные действия останутся в журнале.", task.name()),
                    tr("Остановить"), false);
            if (yes) ctx.taskRunner().cancelCurrent();
        });
    }

    /** Puts the window back, or in the middle when its old place is off the screens now. */
    private void restoreBounds() {
        Settings.WindowState w = ctx.settings().window;
        stage.setWidth(Math.max(MIN_WIDTH, w.width));
        stage.setHeight(Math.max(MIN_HEIGHT, w.height));
        if (w.x != null && w.y != null && isOnScreen(w.x, w.y)) {
            stage.setX(w.x);
            stage.setY(w.y);
        } else {
            stage.centerOnScreen();
        }
        stage.setMaximized(w.maximized);
    }

    private static boolean isOnScreen(double x, double y) {
        return Screen.getScreens().stream().map(Screen::getVisualBounds)
                .anyMatch((Rectangle2D b) -> b.contains(x + 40, y + 20));
    }

    /** Remembers the place of the window. The size of a maximized one is not saved over the normal size. */
    public void saveBounds() {
        if (stage.getScene() == null) return;
        Settings.WindowState w = ctx.settings().window;
        w.maximized = stage.isMaximized();
        if (!stage.isMaximized() && !stage.isIconified()) {
            w.x = stage.getX();
            w.y = stage.getY();
            w.width = stage.getWidth();
            w.height = stage.getHeight();
        }
        ctx.saveSettings();
    }
}
