package com.winx.tools.transfer;

import com.winx.AppContext;
import com.winx.core.Autostart;
import com.winx.core.Background;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.Settings;
import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Transfer;
import com.winx.ui.Desktop;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.Panel;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.WinxDialog;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.winx.core.L.tr;

/** Screen of the transfer: the phone on top, files below. Files can also be dropped here. */
final class TransferView extends VBox {

    private static final String APP_PAGE = "https://github.com/castleque/OptiCore/releases/latest";

    private final TransferTool tool;
    private final Label state = new Label();
    private final VBox phones = new VBox(6);
    private final Label problem = new Label();
    private final Label text = new Label();
    private final ListView<Transfer> list = new ListView<>();
    private final Label total = new Label();
    private final Button disconnect = new Button(tr("[ ОТКЛЮЧИТЬ ]"));
    private final Label how = Dialogs.hint(tr("Откройте OptiCore на телефоне. Подойдёт одна сеть Wi-Fi или точка доступа самого телефона, даже без интернета. Компьютер найдёт телефон сам."));
    private final HBox byHand;

    TransferView(AppContext ctx, TransferTool tool) {
        super(14);
        this.tool = tool;
        Settings.Transfer s = ctx.settings().transfer;

        // the phone
        state.getStyleClass().add("bright");
        state.setWrapText(true);
        disconnect.setOnAction(e -> tool.disconnect());
        disconnect.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(state, Priority.ALWAYS);
        state.setMaxWidth(Double.MAX_VALUE);
        HBox top = new HBox(12, state, disconnect);
        top.setAlignment(Pos.CENTER_LEFT);
        text.getStyleClass().add("muted");
        text.managedProperty().bind(text.textProperty().isNotEmpty());
        problem.getStyleClass().add("bright");
        problem.setWrapText(true);
        problem.managedProperty().bind(problem.textProperty().isNotEmpty());

        TextField address = new TextField();
        address.setPromptText("192.168.1.5");
        address.setPrefColumnCount(12);
        Button go = new Button(tr("[ СОЕДИНИТЬ ]"));
        Runnable typed = () -> {
            TransferTool.Phone p = TransferTool.typed(address.getText());
            if (p == null) problem.setText(tr("Адрес выглядит так: 192.168.1.5. Он написан в приложении на телефоне."));
            else connect(p);
        };
        go.setOnAction(e -> typed.run());
        address.setOnAction(e -> typed.run());
        byHand = new HBox(10, new Label(tr("Телефон не нашёлся? Введите его адрес")), address, go);
        byHand.setAlignment(Pos.CENTER_LEFT);
        byHand.managedProperty().bind(byHand.visibleProperty());
        how.managedProperty().bind(how.visibleProperty());
        Panel phone = new Panel(tr("Телефон"), top, text, how, phones, byHand, problem);
        phone.setMinHeight(USE_PREF_SIZE);

        // files
        Button files = new Button(tr("[ ОТПРАВИТЬ ФАЙЛЫ ]"));
        files.getStyleClass().add("primary");
        files.setOnAction(e -> {
            List<File> f = new FileChooser().showOpenMultipleDialog(getScene().getWindow());
            if (f != null) tool.send(f);
        });
        Button folder = new Button(tr("[ ОТПРАВИТЬ ПАПКУ ]"));
        folder.setOnAction(e -> {
            File f = new DirectoryChooser().showDialog(getScene().getWindow());
            if (f != null) tool.send(List.of(f));
        });
        Button received = new Button(tr("[ ПОЛУЧЕННЫЕ ФАЙЛЫ ]"));
        received.setOnAction(e -> {
            Path p = tool.folder();
            if (Files.isDirectory(p)) Desktop.openFolder(p);
            else WinxDialog.info(getScene().getWindow(), tr("Полученные файлы"), tr("Пока ничего не получено. Файлы с телефона появятся в папке {0}", p));
        });
        Button where = new Button(tr("[ ПАПКА… ]"));
        where.setOnAction(e -> {
            DirectoryChooser c = new DirectoryChooser();
            if (Files.isDirectory(tool.folder())) c.setInitialDirectory(tool.folder().toFile());
            File f = c.showDialog(getScene().getWindow());
            if (f == null) return;
            s.folder = f.getPath();
            ctx.saveSettings();
        });
        Button clear = new Button(tr("[ УБРАТЬ ГОТОВЫЕ ]"));
        clear.setOnAction(e -> tool.hub().clear());
        FlowPane buttons = new FlowPane(8, 8, files, folder, received, where, clear);
        buttons.setMinHeight(Region.USE_PREF_SIZE);

        Label empty = new Label(tr("Перетащите файлы сюда или нажмите «Отправить файлы»."));
        empty.getStyleClass().add("muted");
        empty.setWrapText(true);
        list.setPlaceholder(empty);
        list.setCellFactory(v -> new Row());
        VBox.setVgrow(list, Priority.ALWAYS);
        total.getStyleClass().addAll("muted", "small");

        // background
        CheckBox on = new CheckBox(tr("Оставаться на связи с телефоном, когда окно закрыто"));
        on.setSelected(s.enabled);
        on.selectedProperty().addListener((o, a, v) -> {
            s.enabled = v;
            ctx.saveSettings();
            tool.apply();
        });
        CheckBox start = new CheckBox(tr("Запускать вместе с Windows, без окна"));
        start.setSelected(ctx.settings().autostart);
        start.selectedProperty().addListener((o, a, v) -> {
            ctx.settings().autostart = v;
            ctx.saveSettings();
            Autostart.set(v && Background.active());
        });
        Button app = new Button(tr("[ ПРИЛОЖЕНИЕ ДЛЯ ANDROID ]"));
        app.setOnAction(e -> Desktop.openLink(APP_PAGE));
        CheckBox copy = new CheckBox(tr("Скопированный текст сразу на телефоне"));
        copy.setSelected(s.clipboard);
        copy.selectedProperty().addListener((o, a, v) -> {
            s.clipboard = v;
            ctx.saveSettings();
            tool.applyClipboard();
        });
        CheckBox links = new CheckBox(tr("Открывать ссылки с телефона в браузере"));
        links.setSelected(s.openLinks);
        links.selectedProperty().addListener((o, a, v) -> {
            s.openLinks = v;
            ctx.saveSettings();
        });
        FlowPane bottom = new FlowPane(22, 8, copy, links, on, start, app);
        if (Os.LINUX) bottom.getChildren().removeAll(copy, on, start); // these live near the Windows clock
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setMinHeight(Region.USE_PREF_SIZE);

        getChildren().addAll(phone, buttons, list, total, bottom);

        setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        setOnDragDropped(e -> {
            if (e.getDragboard().hasFiles()) tool.send(List.copyOf(e.getDragboard().getFiles()));
            e.setDropCompleted(e.getDragboard().hasFiles());
            e.consume();
        });

        tool.changesProperty().addListener((o, a, v) -> refresh());
        // phones that went away do not say so
        Timeline clock = new Timeline(new KeyFrame(Duration.seconds(3), e -> refresh()));
        clock.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) clock.stop();
            else clock.play();
        });
        refresh();
    }

    /** Shows the current state. Rows are built again only when the list of phones has changed. */
    private void refresh() {
        Device peer = tool.hub().peer();
        state.setText(peer == null ? tr("Ищу телефон…") : tr("[ OK ] Соединено: {0}", peer.name()));
        disconnect.setVisible(peer != null);
        text.setText(tool.lastText() == null ? "" : tr("Скопировано с телефона: {0}", tool.lastText()));
        how.setVisible(peer == null);
        byHand.setVisible(peer == null);
        if (peer != null) problem.setText("");

        List<TransferTool.Phone> all = tool.phones();
        if (!all.equals(phones.getUserData())) {
            phones.setUserData(all);
            phones.getChildren().setAll(all.stream().map(this::row).toList());
        }

        List<Transfer> now = tool.hub().transfers();
        if (!now.equals(list.getItems())) list.getItems().setAll(now);
        else list.refresh();
        long left = 0;
        long speed = 0;
        for (Transfer t : now) {
            if (!t.active()) continue;
            left += Math.max(0, t.size() - t.done());
            if (t.state() == Transfer.State.RUNNING) speed += t.bytesPerSecond();
        }
        total.setText(left == 0 ? " " : speed == 0 ? tr("Осталось: {0}", Format.bytes(left))
                : tr("Осталось: {0} · {1}/с · {2}", Format.bytes(left), Format.bytes(speed), time(left / speed)));
    }

    static String time(long seconds) {
        return seconds < 60 ? tr("{0} с", Math.max(1, seconds)) : seconds < 3600 ? tr("{0} мин", (seconds + 59) / 60) : tr("{0} ч {1} мин", seconds / 3600, seconds % 3600 / 60);
    }

    /** A phone of the list: its address and what can be done with it now. */
    private HBox row(TransferTool.Phone p) {
        Label name = new Label(p.name());
        name.getStyleClass().add("file-name");
        Label where = new Label(p.address() == null ? tr("не в сети") : p.address());
        where.getStyleClass().addAll("muted", "small");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox r = new HBox(12, name, where, gap);
        r.setAlignment(Pos.CENTER_LEFT);
        if (p.address() != null) {
            Button b = new Button(tr("[ СОЕДИНИТЬ ]"));
            b.setOnAction(e -> connect(p));
            r.getChildren().add(b);
        }
        if (p.paired()) {
            Button b = new Button(tr("[ ЗАБЫТЬ ]"));
            b.setOnAction(e -> {
                if (WinxDialog.confirm(getScene().getWindow(), tr("Забыть телефон"),
                        tr("{0}\n\nЧтобы снова передавать файлы, понадобится ещё раз сверить код.", p.name()), tr("Забыть"), false)) tool.forget(p.id());
            });
            r.getChildren().add(b);
        }
        return r;
    }

    private void connect(TransferTool.Phone p) {
        problem.setText(tr("Соединяюсь…"));
        tool.connect(p, text -> problem.setText(text == null ? "" : text));
    }

    /** What to write about a file. */
    static String status(Transfer t) {
        return switch (t.state()) {
            case WAITING -> tr("ждёт");
            case RUNNING -> t.size() > 0 ? t.done() * 100 / t.size() + "%" : Format.bytes(t.done());
            case DONE -> t.incoming ? tr("получено") : tr("отправлено");
            case CANCELLED -> tr("отменено");
            case FAILED -> switch (t.problem()) {
                case NONE -> tr("связь прервалась");
                case NOT_READ -> tr("файл не прочитан");
                case NOT_SAVED -> tr("не сохранился: проверьте место");
                case REFUSED -> tr("отменено на другом устройстве");
            };
        };
    }

    private final class Row extends ListCell<Transfer> {

        private final Label arrow = new Label();
        private final Label name = new Label();
        private final Label size = new Label();
        private final Label status = new Label();
        private final SquareBar bar = new SquareBar();
        private final Button button = new Button();
        private final HBox line;

        /** A file of the list. The row is made once and is filled again for each file it shows. */
        Row() {
            getStyleClass().add("clip-cell");
            name.getStyleClass().add("file-name");
            name.setMinWidth(60);
            size.getStyleClass().addAll("muted", "small");
            status.getStyleClass().add("small");
            for (Label l : List.of(arrow, size, status)) l.setMinWidth(USE_PREF_SIZE);
            bar.setPrefWidth(156);
            bar.setMaxSize(156, USE_PREF_SIZE);
            bar.managedProperty().bind(bar.visibleProperty());
            button.getStyleClass().add("clip-button");
            button.setMinWidth(USE_PREF_SIZE);
            button.setFocusTraversable(false);
            button.setOnMouseClicked(MouseEvent::consume);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            line = new HBox(10, arrow, name, size, gap, bar, status, button);
            line.setAlignment(Pos.CENTER_LEFT);
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(Transfer t, boolean none) {
            super.updateItem(t, none);
            if (none || t == null) {
                setGraphic(null);
                return;
            }
            arrow.setText(t.incoming ? "←" : "→");
            name.setText(t.path);
            size.setText(t.size() < 0 ? "" : Format.bytes(t.size()));
            status.setText(status(t));
            bar.setVisible(t.state() == Transfer.State.RUNNING && t.size() > 0);
            if (bar.isVisible()) bar.setProgress((double) t.done() / t.size());
            boolean show = t.state() == Transfer.State.DONE && t.result() instanceof Path;
            button.setVisible(t.active() || show);
            button.setText(show ? tr("В ПАПКЕ") : tr("ОТМЕНА"));
            button.setOnAction(e -> {
                if (t.active()) tool.hub().cancel(t);
                else if (t.result() instanceof Path p) Desktop.showFile(p);
            });
            setGraphic(line);
        }
    }
}
