package com.winx.tools.clipboard;

import com.winx.tools.clipboard.logic.Clip;
import com.winx.tools.clipboard.logic.ClipKind;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.winx.core.L.tr;

/** Search, tabs and the list of copied things. The same in the window of OptiCore and over other programs. */
final class ClipboardPane extends VBox {

    private record Tab(String title, Predicate<Clip> has) {}

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int THUMB = 64;

    private final ClipboardTool tool;
    private final Consumer<Clip> onPick;
    /** «В сейф» on a text; null where there is no «Сейф» (the window over other programs). */
    private final Consumer<Clip> toVault;
    private final List<Tab> tabs = List.of(
            new Tab(tr("ВСЁ"), c -> true),
            new Tab(tr("ТЕКСТ"), c -> c.kind() == ClipKind.TEXT),
            new Tab(tr("ССЫЛКИ"), c -> c.kind() == ClipKind.LINK),
            new Tab(tr("КОД"), c -> c.kind() == ClipKind.CODE),
            new Tab(tr("КАРТИНКИ"), c -> c.kind() == ClipKind.IMAGE),
            new Tab(tr("ФАЙЛЫ"), c -> c.kind() == ClipKind.FILES),
            new Tab(tr("ЗАКРЕПЛЁННОЕ"), Clip::pinned));
    private final List<Button> buttons = new ArrayList<>();
    private final ListView<Clip> list = new ListView<>();
    final TextField search = new TextField();
    private final Label empty = new Label();
    private int tab;
    /** Small pictures, so scrolling does not decrypt them again. */
    private final Map<Long, Image> thumbs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Image> e) {
            return size() > 60;
        }
    };

    /** @param onPick Enter or a click on a line */
    ClipboardPane(ClipboardTool tool, Consumer<Clip> onPick) {
        this(tool, onPick, null);
    }

    ClipboardPane(ClipboardTool tool, Consumer<Clip> onPick, Consumer<Clip> toVault) {
        super(10);
        this.tool = tool;
        this.onPick = onPick;
        this.toVault = toVault;
        search.setPromptText(tr("Поиск по истории"));
        search.textProperty().addListener(o -> refill(true));
        FlowPane row = new FlowPane(6, 6);
        for (int i = 0; i < tabs.size(); i++) {
            int n = i;
            Button b = new Button();
            b.setFocusTraversable(false);
            b.setOnAction(e -> select(n));
            buttons.add(b);
        }
        row.getChildren().setAll(buttons);
        empty.getStyleClass().add("muted");
        empty.setWrapText(true);
        list.setPlaceholder(empty);
        list.setCellFactory(v -> new Cell());
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(search, row, list);
        addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        tool.changesProperty().addListener((o, a, v) -> refill(false));
        select(0);
    }

    void select(int n) {
        tab = Math.floorMod(n, tabs.size());
        for (int i = 0; i < buttons.size(); i++) {
            buttons.get(i).getStyleClass().remove("primary");
            if (i == tab) buttons.get(i).getStyleClass().add("primary");
        }
        refill(true);
    }

    /** Counts the tabs again and shows what fits the tab and the search. Keeps the selected row unless toTop. */
    private void refill(boolean toTop) {
        List<Clip> all = tool.clips();
        for (int i = 0; i < tabs.size(); i++) {
            long n = all.stream().filter(tabs.get(i).has()).count();
            buttons.get(i).setText(tabs.get(i).title() + (n == 0 ? "" : "  " + n));
        }
        String q = search.getText().strip().toLowerCase(Locale.ROOT);
        int was = list.getSelectionModel().getSelectedIndex();
        list.getItems().setAll(all.stream().filter(tabs.get(tab).has()).filter(c -> c.matches(q)).toList());
        empty.setText(all.isEmpty() ? tr("Пока пусто. Скопируйте что-нибудь, и оно появится здесь.") : tr("Ничего не найдено."));
        if (list.getItems().isEmpty()) return;
        list.getSelectionModel().select(toTop ? 0 : Math.max(0, Math.min(was, list.getItems().size() - 1)));
        if (toTop) list.scrollTo(0);
    }

    private void key(KeyEvent e) {
        Clip c = list.getSelectionModel().getSelectedItem();
        int i = list.getSelectionModel().getSelectedIndex();
        switch (e.getCode()) {
            case UP -> move(i - 1);
            case DOWN -> move(i + 1);
            case PAGE_UP -> move(i - 8);
            case PAGE_DOWN -> move(i + 8);
            case TAB -> select(tab + (e.isShiftDown() ? -1 : 1));
            case ENTER -> {
                if (c != null) onPick.accept(c);
            }
            case DELETE -> {
                if (c == null || search.getCaretPosition() < search.getLength()) return; // deletes a letter of the search
                tool.change(h -> h.remove(c.id()));
            }
            case P -> {
                if (!e.isControlDown() || c == null) return;
                tool.change(h -> h.pin(c.id(), !c.pinned()));
            }
            default -> {
                return;
            }
        }
        e.consume();
    }

    private void move(int to) {
        int n = list.getItems().size();
        if (n == 0) return;
        int at = Math.max(0, Math.min(n - 1, to));
        list.getSelectionModel().select(at);
        list.scrollTo(Math.max(0, at - 2));
    }

    static String when(long time) {
        ZonedDateTime t = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());
        LocalDate today = LocalDate.now();
        if (t.toLocalDate().equals(today)) return TIME.format(t);
        if (t.toLocalDate().equals(today.minusDays(1))) return tr("вчера {0}", TIME.format(t));
        return DAY.format(t);
    }

    private final class Cell extends ListCell<Clip> {

        private final Button pin = new Button();
        private final Button remove = new Button("×");
        private final Button vault = new Button(tr("В СЕЙФ"));

        Cell() {
            for (Button b : List.of(pin, remove, vault)) {
                b.setFocusTraversable(false);
                b.setMinWidth(Region.USE_PREF_SIZE);
                b.getStyleClass().add("clip-button");
            }
            pin.setOnAction(e -> {
                Clip c = getItem();
                tool.change(h -> h.pin(c.id(), !c.pinned()));
            });
            remove.setOnAction(e -> {
                Clip c = getItem();
                tool.change(h -> h.remove(c.id()));
            });
            vault.setOnAction(e -> {
                if (toVault != null) toVault.accept(getItem());
            });
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && getItem() != null) onPick.accept(getItem());
            });
            setPrefWidth(0); // as wide as the list
            getStyleClass().add("clip-cell");
        }

        @Override
        protected void updateItem(Clip c, boolean none) {
            super.updateItem(c, none);
            if (none || c == null) {
                setGraphic(null);
                return;
            }
            pin.setText(c.pinned() ? tr("ОТКРЕПИТЬ") : tr("ЗАКРЕПИТЬ"));
            Label when = new Label((c.pinned() ? "● " : "") + ClipboardPane.when(c.time()));
            when.getStyleClass().addAll("muted", "small");
            when.setMinWidth(Region.USE_PREF_SIZE);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox tools = new HBox(6, pin, remove);
            if (toVault != null && c.text() != null) tools.getChildren().add(0, vault);
            tools.visibleProperty().bind(hoverProperty().or(selectedProperty()));
            tools.setOnMouseClicked(MouseEvent::consume); // the buttons do not choose the line
            tools.setAlignment(Pos.CENTER_RIGHT);
            tools.setMinWidth(Region.USE_PREF_SIZE);
            HBox line = new HBox(10, body(c), gap, tools, when);
            line.setAlignment(Pos.CENTER_LEFT);
            setGraphic(line);
        }

        private Node body(Clip c) {
            if (c.kind() == ClipKind.IMAGE) {
                ImageView v = new ImageView(thumbs.get(c.id()));
                v.setPreserveRatio(true);
                v.setFitHeight(THUMB);
                v.setFitWidth(THUMB * 3);
                if (v.getImage() == null) load(c, v);
                Label size = new Label(c.width() + " × " + c.height());
                size.getStyleClass().add("secondary");
                HBox box = new HBox(10, v, size);
                box.setAlignment(Pos.CENTER_LEFT);
                box.setMinHeight(THUMB);
                return box;
            }
            String text;
            if (c.kind() == ClipKind.FILES) {
                File first = new File(c.files().get(0));
                text = (first.getName().isEmpty() ? first.getPath() : first.getName())
                        + (c.files().size() > 1 ? " " + tr("и ещё {0}", c.files().size() - 1) : "")
                        + (first.getParent() == null ? "" : "\n" + first.getParent());
            } else {
                String s = c.text().length() > 600 ? c.text().substring(0, 600) : c.text();
                List<String> lines = s.lines().filter(l -> !l.isBlank()).limit(3).map(l -> l.replace("\t", "    ")).toList();
                text = String.join("\n", c.kind() == ClipKind.CODE ? lines : lines.stream().map(String::strip).toList());
            }
            Label l = new Label(text);
            l.setMinWidth(0);
            l.getStyleClass().add("file-name");
            return l;
        }

        private void load(Clip c, ImageView v) {
            CompletableFuture.supplyAsync(() -> {
                byte[] png = tool.picture(c);
                return png == null ? null : new Image(new ByteArrayInputStream(png), THUMB * 6, THUMB * 2, true, true);
            }).thenAccept(i -> Platform.runLater(() -> {
                if (i == null) return;
                thumbs.put(c.id(), i);
                v.setImage(i);
            }));
        }
    }
}
