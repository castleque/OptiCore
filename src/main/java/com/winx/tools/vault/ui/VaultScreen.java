package com.winx.tools.vault.ui;

import com.winx.tools.vault.VaultSession;
import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultCheck;
import com.winx.tools.vault.model.VaultItem;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.WinxDialog;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.winx.core.L.tr;

/** «Сейф» open: the table of records with search, kinds, and what can be done with them. */
final class VaultScreen extends VBox {

    private final VaultSession session;
    private final Consumer<String> copySecret;
    private final TableView<VaultItem> table = new TableView<>();
    private final TextField search = new TextField();
    private final List<Button> kindButtons = new ArrayList<>();
    private final Label empty = new Label();
    private final Label done = new Label(" ");
    private Kind kind;

    VaultScreen(VaultSession session, Consumer<String> copySecret) {
        super(10);
        this.session = session;
        this.copySecret = copySecret;

        search.setPromptText(tr("Поиск по названию"));
        search.textProperty().addListener(o -> reload());

        FlowPane kinds = new FlowPane(6, 6);
        kinds.getChildren().add(kindButton(null));
        for (Kind k : Kind.values()) kinds.getChildren().add(kindButton(k));

        table.getColumns().add(column(tr("Вид"), i -> i.kind().label(), 110));
        table.getColumns().add(column(tr("Название"), VaultItem::title, 260));
        table.getColumns().add(column(tr("Логин или карта"), VaultItem::shortLine, 220));
        table.getColumns().add(column(tr("Изменено"), VaultItem::updated, 140));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        empty.getStyleClass().add("muted");
        empty.setWrapText(true);
        table.setPlaceholder(empty);
        table.setRowFactory(t -> {
            TableRow<VaultItem> r = new TableRow<>();
            r.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !r.isEmpty()) details(r.getItem());
            });
            return r;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        Button add = new Button(tr("[ + ДОБАВИТЬ ]"));
        add.getStyleClass().add("primary");
        add.setOnAction(e -> add(null));
        Button open = selected(new Button(tr("[ ОТКРЫТЬ ]")), this::details);
        Button edit = selected(new Button(tr("[ ИЗМЕНИТЬ ]")), this::edit);
        Button copy = selected(new Button(tr("[ КОПИРОВАТЬ ]")), this::copyMain);
        Button remove = selected(new Button(tr("[ УДАЛИТЬ ]")), this::remove);
        FlowPane actions = new FlowPane(8, 8, add, open, edit, copy, remove);
        actions.setAlignment(Pos.CENTER_LEFT);

        done.getStyleClass().addAll("muted", "small");
        getChildren().addAll(search, kinds, table, actions, done);
        select(null);
    }

    private Button kindButton(Kind k) {
        Button b = new Button();
        b.setUserData(k);
        b.setFocusTraversable(false);
        b.setOnAction(e -> select(k));
        kindButtons.add(b);
        return b;
    }

    private Button selected(Button b, Consumer<VaultItem> what) {
        b.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        b.setOnAction(e -> {
            VaultItem i = table.getSelectionModel().getSelectedItem();
            if (i != null) what.accept(i);
        });
        return b;
    }

    private static TableColumn<VaultItem, String> column(String name, Function<VaultItem, String> value, double width) {
        TableColumn<VaultItem, String> c = new TableColumn<>(name);
        c.setCellValueFactory(d -> new SimpleStringProperty(value.apply(d.getValue())));
        c.setPrefWidth(width);
        return c;
    }

    private void select(Kind k) {
        kind = k;
        for (Button b : kindButtons) {
            b.getStyleClass().remove("primary");
            if (b.getUserData() == k) b.getStyleClass().add("primary");
        }
        reload();
    }

    /** Reads the records again from the file: the search and the kind are SQL, not a filter here. */
    void reload() {
        String q = search.getText();
        Kind k = kind;
        long was = table.getSelectionModel().getSelectedItem() == null ? -1 : table.getSelectionModel().getSelectedItem().id();
        session.run(() -> new Object[]{session.vault().items().find(q, k), session.vault().items().countByKind()}, r -> {
            @SuppressWarnings("unchecked") List<VaultItem> items = (List<VaultItem>) r[0];
            @SuppressWarnings("unchecked") Map<Kind, Integer> counts = (Map<Kind, Integer>) r[1];
            int total = counts.values().stream().mapToInt(Integer::intValue).sum();
            for (Button b : kindButtons) {
                Kind bk = (Kind) b.getUserData();
                int n = bk == null ? total : counts.getOrDefault(bk, 0);
                b.setText((bk == null ? tr("ВСЁ") : bk.label().toUpperCase()) + (n == 0 ? "" : "  " + n));
            }
            table.getItems().setAll(items);
            empty.setText(total == 0 ? tr("В сейфе пока пусто. Нажмите «Добавить» или кнопку «В сейф» у записи из истории.") : tr("Ничего не найдено."));
            items.stream().filter(i -> i.id() == was).findFirst().ifPresent(i -> table.getSelectionModel().select(i));
        }, this::problem);
    }

    /** @param copied text from the clipboard history, to start the form with; null for an empty form */
    void add(String copied) {
        session.touch();
        VaultItem start;
        if (copied == null) {
            start = VaultItem.empty(kind == null ? Kind.PASSWORD : kind);
        } else {
            Kind guess = VaultCheck.guess(copied);
            start = switch (guess) {
                case CARD -> new VaultItem(0, Kind.CARD, tr("Карта"), copied.strip(), "", "", "", "", "", "");
                case PASSWORD -> new VaultItem(0, Kind.PASSWORD, "", "", copied.strip(), "", "", "", "", "");
                default -> new VaultItem(0, Kind.NOTE, "", "", "", "", "", "", copied, "");
            };
        }
        VaultItem i = ItemForm.show(getScene().getWindow(), start);
        if (i == null) return;
        session.run(() -> session.vault().items().insert(i), saved -> {
            say(tr("[ OK ] Сохранено: {0}", saved.title()));
            reload();
        }, this::problem);
    }

    private void edit(VaultItem was) {
        session.touch();
        VaultItem i = ItemForm.show(getScene().getWindow(), was);
        if (i == null) return;
        session.run(() -> session.vault().items().update(i), saved -> {
            say(tr("[ OK ] Сохранено: {0}", saved.title()));
            reload();
        }, this::problem);
    }

    private void remove(VaultItem i) {
        session.touch();
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Удалить запись"),
                tr("«{0}» будет удалена из сейфа. Вернуть её можно только из резервной копии.", i.title()), tr("Удалить"), true)) return;
        session.run(() -> {
            session.vault().items().delete(i.id());
            return null;
        }, x -> {
            say(tr("Удалено: {0}", i.title()));
            reload();
        }, this::problem);
    }

    private void details(VaultItem i) {
        session.touch();
        ItemDetails.show(getScene().getWindow(), i, copySecret);
    }

    /** The field one copies most: the password, the card number, the text of the note. */
    private void copyMain(VaultItem i) {
        session.touch();
        String what = switch (i.kind()) {
            case PASSWORD, OTHER -> i.secret().isEmpty() ? i.login() : i.secret();
            case CARD -> VaultCheck.digits(i.login());
            case NOTE -> i.note();
        };
        if (what.isEmpty()) return;
        copySecret.accept(what);
        say(tr("[ OK ] Скопировано. Через 30 секунд сотрётся из буфера обмена."));
    }

    void report() {
        session.run(() -> VaultReport.text(session.vault().items().countByKind(), session.vault().items().find("", null), YearMonth.now()),
                text -> WinxDialog.info(getScene().getWindow(), tr("Сводка сейфа"), text), this::problem);
    }

    private void say(String text) {
        done.setText(text);
    }

    private void problem(Exception e) {
        say(tr("[ !! ] Не получилось: {0}", e.getMessage()));
    }

    static Label hint(String text) {
        return Dialogs.hint(text);
    }

    static HBox spread(Region left, Region... right) {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox b = new HBox(8, left, gap);
        b.getChildren().addAll(right);
        b.setAlignment(Pos.CENTER_LEFT);
        return b;
    }
}
