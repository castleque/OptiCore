package com.winx.tools.network;

import com.winx.core.Settings;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * «Расширенный запуск»: every knob of the internet test, with an [ i ] explanation on each row.
 * Returns true when the user pressed «Запустить»; the values are then written to {@code target}.
 */
final class AdvancedDialog {

    private final Settings.NetworkAdvanced target;
    private final List<Runnable> commits = new ArrayList<>();
    private final List<Runnable> resets = new ArrayList<>();
    private final GridPane grid = new GridPane();
    private final Label estimate = new Label();
    private final Settings.NetworkAdvanced draft = new Settings.NetworkAdvanced();
    private int row;
    private boolean started;

    private AdvancedDialog(Settings.NetworkAdvanced target) {
        this.target = target;
    }

    static boolean show(Window owner, Settings.NetworkAdvanced settings) {
        return new AdvancedDialog(settings).open(owner);
    }

    /** Builds the window and waits for it. Edits a copy, so "Cancel" leaves the settings as they were. */
    private boolean open(Window owner) {
        Stage stage = Dialogs.stage(owner, tr("Расширенный запуск"));
        copy(target, draft);
        grid.setHgap(14);
        grid.setVgap(7);
        ColumnConstraints name = new ColumnConstraints();
        name.setHgrow(Priority.ALWAYS);
        ColumnConstraints control = new ColumnConstraints();
        control.setHalignment(javafx.geometry.HPos.RIGHT);
        control.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints info = new ColumnConstraints();
        info.setMinWidth(Region.USE_PREF_SIZE);
        grid.getColumnConstraints().addAll(name, control, info);

        section(tr("ПИНГ"));
        number(tr("Замеров пинга"), 5, 100, 1, () -> draft.pings, v -> draft.pings = v,
                tr("Сколько маленьких запросов отправить. Пинг — медиана, джиттер — средняя разница между соседними замерами, потери — запросы без ответа за 2 секунды. Больше замеров — точнее, но дольше."));
        CheckBox bloat = toggle(tr("Тест Bufferbloat"), () -> draft.bufferbloat, v -> draft.bufferbloat = v,
                tr("Пинг под нагрузкой: пока идёт загрузка, отдельное соединение продолжает пинговать. Показывает, насколько интернет тормозит, когда кто-то что-то качает. Оценка от A до F. Нужен включённый тест загрузки."));

        section(tr("ИГРОВОЙ ТЕСТ"));
        CheckBox game = toggle(tr("Имитация игры"), () -> draft.game, v -> draft.game = v,
                tr("Отправляет небольшие пакеты с постоянной частотой, как онлайн-игра. Показывает задержку, её разброс, опоздавшие (на 50 мс медленнее обычного — заметный рывок в игре) и потерянные пакеты (нет ответа за 2 секунды). По нему ставится оценка «Игры онлайн»."));
        Spinner<Integer> tick = number(tr("Частота тиков (Гц)"), 1, 128, 1, () -> draft.tickRate, v -> draft.tickRate = v,
                tr("Сколько пакетов в секунду. 64 — как в CS2 и Valorant, 20–30 — как во многих MMO и battle royale, 128 — соревновательные серверы."));
        CheckBox random = toggle(tr("Случайный размер пакетов"), () -> draft.randomSize, v -> draft.randomSize = v,
                tr("Размер каждого пакета случайный — от половины до полутора заданного. В играх пакеты разного размера: так тест ближе к настоящей игре."));
        Spinner<Integer> size = number(tr("Размер пакета (байт)"), 0, 65536, 100, () -> draft.packetBytes, v -> draft.packetBytes = v,
                tr("Сколько байт приходит в ответ на каждый пакет. Обычный игровой пакет — 100–1200 байт."));
        Spinner<Integer> gameSec = number(tr("Длительность (с)"), 3, 60, 1, () -> draft.gameSeconds, v -> draft.gameSeconds = v,
                tr("Сколько секунд слать пакеты. Первая секунда — разгон, она не считается."));

        section(tr("СКОРОСТЬ"));
        CheckBox down = toggle(tr("Тест загрузки"), () -> draft.download, v -> draft.download = v,
                tr("Скачивание с сервера теста. Без него не будет оценок «Видеозвонки» и «Стриминг 4K» и теста Bufferbloat."));
        CheckBox up = toggle(tr("Тест отдачи"), () -> draft.upload, v -> draft.upload = v,
                tr("Отправка на сервер теста. Без него не будет оценок «Видеозвонки» и «Стрим (отдача)»."));
        Spinner<Integer> streams = number(tr("Потоков"), 1, 16, 1, () -> draft.streams, v -> draft.streams = v,
                tr("Сколько соединений качают одновременно. Один поток показывает скорость одной загрузки, несколько — всю ширину канала. Обычно 4."));
        Spinner<Integer> speedSec = number(tr("Длительность каждого (с)"), 5, 30, 1, () -> draft.speedSeconds, v -> draft.speedSeconds = v,
                tr("Сколько секунд длится загрузка и столько же — отдача. Первые 2 секунды — разгон, они не считаются."));

        for (Node n : List.of(tick, random, size, gameSec)) n.disableProperty().bind(game.selectedProperty().not());
        for (Node n : List.of(streams, speedSec)) {
            n.disableProperty().bind(down.selectedProperty().not().and(up.selectedProperty().not()));
        }
        bloat.disableProperty().bind(down.selectedProperty().not());
        for (CheckBox c : List.of(bloat, game, random, down, up)) c.selectedProperty().addListener((o, a, b) -> refreshEstimate());

        estimate.getStyleClass().addAll("muted", "small");
        estimate.setWrapText(true);
        Label note = Dialogs.hint(tr("MTU и UDP здесь не настраиваются: тест идёт через веб-сервер Cloudflare, а там пакеты режет сама сеть. Потери считаются по пакетам без ответа."));
        note.setMinHeight(Region.USE_PREF_SIZE);
        estimate.setMinHeight(Region.USE_PREF_SIZE);

        Button defaults = new Button(tr("[ ПО УМОЛЧАНИЮ ]"));
        defaults.setOnAction(e -> {
            copy(new Settings.NetworkAdvanced(), draft);
            resets.forEach(Runnable::run);
            refreshEstimate();
        });
        Button back = new Button(tr("[ НАЗАД ]"));
        back.setOnAction(e -> stage.close());
        Button run = new Button(tr("[ ЗАПУСТИТЬ ]"));
        run.getStyleClass().add("primary");
        run.setDefaultButton(true);
        run.setOnAction(e -> {
            commits.forEach(Runnable::run);
            copy(draft, target);
            started = true;
            stage.close();
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox actions = new HBox(10, defaults, gap, back, run);
        actions.setAlignment(Pos.CENTER_RIGHT);
        for (Button b : List.of(defaults, back, run)) b.setMinWidth(Region.USE_PREF_SIZE);

        resets.forEach(Runnable::run);
        refreshEstimate();
        VBox root = new VBox(12, Dialogs.title(tr("РАСШИРЕННЫЙ ЗАПУСК")), grid, estimate, note, actions);
        Dialogs.showAndWait(stage, owner, root, 560);
        return started;
    }

    // ================================================================== rows

    private void section(String title) {
        Label l = new Label(title);
        l.getStyleClass().add("section-title");
        GridPane.setMargin(l, new Insets(row == 0 ? 0 : 8, 0, 0, 0));
        grid.add(l, 0, row++, 3, 1);
    }

    private CheckBox toggle(String name, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set, String about) {
        CheckBox box = new CheckBox();
        box.selectedProperty().addListener((o, a, v) -> set.accept(v));
        resets.add(() -> box.setSelected(get.getAsBoolean()));
        addRow(name, box, about);
        return box;
    }

    private Spinner<Integer> number(String name, int min, int max, int step, java.util.function.IntSupplier get,
                                    java.util.function.IntConsumer set, String about) {
        Spinner<Integer> s = new Spinner<>();
        SpinnerValueFactory.IntegerSpinnerValueFactory f = new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, get.getAsInt(), step);
        s.setValueFactory(f);
        s.setEditable(true);
        s.setPrefWidth(110);
        s.valueProperty().addListener((o, a, v) -> {
            if (v != null) set.accept(v);
            refreshEstimate();
        });
        // typed text counts even without Enter
        Runnable commit = () -> {
            try {
                int v = Integer.parseInt(s.getEditor().getText().strip());
                f.setValue(Math.max(min, Math.min(max, v)));
            } catch (NumberFormatException ex) {
                s.getEditor().setText(String.valueOf(f.getValue()));
            }
        };
        s.getEditor().focusedProperty().addListener((o, was, now) -> {
            if (!now) commit.run();
        });
        commits.add(commit);
        resets.add(() -> f.setValue(get.getAsInt()));
        addRow(name, s, about);
        return s;
    }

    /** A row with a name, a control and an [ i ] mark that explains it. */
    private void addRow(String name, Node control, String about) {
        Label n = new Label(name);
        n.getStyleClass().add("secondary");
        n.setMinWidth(Region.USE_PREF_SIZE);
        Label info = new Label("[ i ]");
        info.getStyleClass().add("info-mark");
        Tooltip tip = new Tooltip(about);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        tip.setShowDelay(Duration.millis(150));
        tip.setShowDuration(Duration.seconds(30));
        info.setTooltip(tip);
        Tooltip.install(n, tip);
        grid.add(n, 0, row);
        grid.add(control, 1, row);
        grid.add(info, 2, row);
        row++;
    }

    private void refreshEstimate() {
        int sec = 2 + Math.max(1, draft.pings / 5); // connection + pings at ~5 per second
        if (draft.game) sec += 1 + draft.gameSeconds + 1;
        if (draft.download) sec += draft.speedSeconds + 1;
        if (draft.upload) sec += draft.speedSeconds + 1;
        String packets = draft.game ? tr(" · игровой тест — {0} пакетов", draft.tickRate * draft.gameSeconds) : "";
        estimate.setText(tr("Тест займёт около {0} с{1}.", sec, packets));
    }

    /** Copies all the fields from one set of options to another. */
    static void copy(Settings.NetworkAdvanced from, Settings.NetworkAdvanced to) {
        to.pings = from.pings;
        to.bufferbloat = from.bufferbloat;
        to.game = from.game;
        to.tickRate = from.tickRate;
        to.packetBytes = from.packetBytes;
        to.randomSize = from.randomSize;
        to.gameSeconds = from.gameSeconds;
        to.download = from.download;
        to.upload = from.upload;
        to.streams = from.streams;
        to.speedSeconds = from.speedSeconds;
    }
}
