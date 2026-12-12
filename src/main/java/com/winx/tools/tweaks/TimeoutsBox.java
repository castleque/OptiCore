package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Power;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** When the screen goes off and the computer falls asleep: lists for "plugged in" and, on a laptop, "on battery". */
final class TimeoutsBox extends VBox {

    /** Seconds offered in the lists; 0 = never. */
    private static final List<Long> TIMES = List.of(60L, 120L, 180L, 300L, 600L, 900L, 1200L, 1800L, 3600L, 7200L, 10800L, 18000L, 0L);

    private final boolean laptop;
    private final Consumer<Map<Power.Timeout, long[]>> onApply;
    private final Map<Power.Timeout, List<ComboBox<Long>>> boxes = new EnumMap<>(Power.Timeout.class);
    private final Button apply = Ui.button("ПРИМЕНИТЬ", () -> apply());
    private Map<Power.Timeout, long[]> now = Map.of();

    /** @param onApply gets only what was changed */
    TimeoutsBox(boolean laptop, Consumer<Map<Power.Timeout, long[]>> onApply) {
        super(8);
        this.laptop = laptop;
        this.onApply = onApply;
        apply.getStyleClass().add("primary");
    }

    void show(Map<Power.Timeout, long[]> values) {
        now = values;
        boxes.clear();
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(8);
        if (laptop) grid.addRow(0, new Label(), Ui.muted("от сети"), Ui.muted("от батареи"));
        int y = 1;
        for (Map.Entry<Power.Timeout, long[]> e : values.entrySet()) {
            List<ComboBox<Long>> row = new ArrayList<>(List.of(list(e.getValue()[0])));
            if (laptop) row.add(list(e.getValue()[1]));
            boxes.put(e.getKey(), row);
            Label name = Ui.secondary(e.getKey().label);
            name.setMinWidth(Region.USE_PREF_SIZE);
            grid.add(name, 0, y);
            for (int i = 0; i < row.size(); i++) grid.add(row.get(i), i + 1, y);
            y++;
        }
        apply.setDisable(true);
        getChildren().setAll(grid, apply, Ui.muted("Через сколько без вас гаснет экран и засыпает компьютер. Для текущей схемы питания."
                + (laptop ? " «Никогда» от батареи быстро её разряжает." : "")));
    }

    private ComboBox<Long> list(long value) {
        ComboBox<Long> b = new ComboBox<>();
        if (!TIMES.contains(value)) b.getItems().add(value); // set elsewhere to something unusual
        b.getItems().addAll(TIMES);
        b.setConverter(new StringConverter<>() {
            @Override public String toString(Long s) { return s == null ? "" : time(s); }
            @Override public Long fromString(String s) { return null; }
        });
        b.setValue(value);
        b.setPrefWidth(130);
        b.valueProperty().addListener((o, was, is) -> apply.setDisable(changed().isEmpty()));
        return b;
    }

    private Map<Power.Timeout, long[]> changed() {
        Map<Power.Timeout, long[]> out = new EnumMap<>(Power.Timeout.class);
        boxes.forEach((t, row) -> {
            long[] was = now.get(t);
            // on a PC without a battery its value stays as it is
            long[] is = {row.get(0).getValue(), row.size() > 1 ? row.get(1).getValue() : was[1]};
            if (!Arrays.equals(was, is)) out.put(t, is);
        });
        return out;
    }

    private void apply() {
        Map<Power.Timeout, long[]> c = changed();
        if (!c.isEmpty()) onApply.accept(c);
    }

    static String describe(Map<Power.Timeout, long[]> m, boolean laptop) {
        return m.entrySet().stream().map(e -> e.getKey().label.toLowerCase(Locale.ROOT) + ": " + time(e.getValue()[0])
                + (laptop ? " от сети, " + time(e.getValue()[1]) + " от батареи" : "")).collect(Collectors.joining("; "));
    }

    static String time(long sec) {
        return sec == 0 ? "никогда" : sec % 3600 == 0 ? sec / 3600 + " ч" : sec % 60 == 0 ? sec / 60 + " мин" : sec + " с";
    }
}
