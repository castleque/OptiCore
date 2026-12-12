package com.winx.tools.tweaks;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.winx.core.L.tr;

/**
 * Rows with a tick that shows the wanted state of something (on/off), and one [ ПРИМЕНИТЬ ] that
 * hands over only the rows whose tick differs from how things are now.
 */
final class Checklist<T> extends VBox {

    /** One row: the tick, and what to show around it. */
    record Row<T>(T item, CheckBox box, boolean now) {}

    private final List<Row<T>> rows = new ArrayList<>();
    private final VBox list = new VBox(10);
    private final Button apply;
    private final Button reset = Ui.button(tr("ОТМЕНИТЬ ВЫБОР"), this::resetTicks);

    /**
     * @param applyText text of the apply button
     * @param onApply   gets item → wanted state for the changed rows
     */
    Checklist(String applyText, Consumer<Map<T, Boolean>> onApply) {
        super(12);
        apply = Ui.button(applyText, () -> onApply.accept(changes()));
        apply.getStyleClass().add("primary");
        HBox bar = new HBox(10, apply, reset);
        bar.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(list, bar);
        refresh();
    }

    /**
     * @param body builds what stands right of the tick (title, badges, about)
     */
    void setItems(List<T> items, Function<T, Boolean> now, Function<T, String> title, Function<T, Node> body) {
        setItems(items, now, title, body, x -> null);
    }

    /** @param group caption above the first row of each run with the same one; null = no caption */
    void setItems(List<T> items, Function<T, Boolean> now, Function<T, String> title, Function<T, Node> body, Function<T, String> group) {
        rows.clear();
        list.getChildren().clear();
        String last = null;
        for (T item : items) {
            String g = group.apply(item);
            if (g != null && !g.equals(last)) {
                Label caption = new Label(g);
                caption.getStyleClass().add("panel-title");
                if (!rows.isEmpty()) VBox.setMargin(caption, new javafx.geometry.Insets(12, 0, 0, 0));
                list.getChildren().add(caption);
            }
            last = g;
            boolean on = now.apply(item);
            CheckBox box = new CheckBox(title.apply(item));
            box.setSelected(on);
            box.setMinWidth(Region.USE_PREF_SIZE);
            box.selectedProperty().addListener((o, a, b) -> refresh());
            rows.add(new Row<>(item, box, on));
            Node extra = body.apply(item);
            VBox cell = extra == null ? new VBox(box) : new VBox(4, box, extra);
            if (extra != null) VBox.setMargin(extra, new javafx.geometry.Insets(0, 0, 0, 26));
            HBox.setHgrow(cell, Priority.ALWAYS);
            list.getChildren().add(cell);
        }
        refresh();
    }

    /** Ticks rows by a rule (e.g. «рекомендуемые»); others keep their tick. */
    void tick(Function<T, Boolean> rule) {
        for (Row<T> r : rows) if (rule.apply(r.item())) r.box().setSelected(true);
    }

    void untick(Function<T, Boolean> rule) {
        for (Row<T> r : rows) if (rule.apply(r.item())) r.box().setSelected(false);
    }

    Map<T, Boolean> changes() {
        Map<T, Boolean> m = new LinkedHashMap<>();
        for (Row<T> r : rows) if (r.box().isSelected() != r.now()) m.put(r.item(), r.box().isSelected());
        return m;
    }

    /** Rows that OptiCore changed: item → the state it had before. {@code original} gives "true"/"false" or null. */
    Map<T, Boolean> originals(Function<T, String> original) {
        Map<T, Boolean> m = new LinkedHashMap<>();
        for (Row<T> r : rows) {
            String was = original.apply(r.item());
            if (was != null && Boolean.parseBoolean(was) != r.now()) m.put(r.item(), Boolean.parseBoolean(was));
        }
        return m;
    }

    boolean isEmpty() {
        return rows.isEmpty();
    }

    void setBusy(boolean busy) {
        list.setDisable(busy);
        apply.setDisable(busy || changes().isEmpty());
        reset.setDisable(busy || changes().isEmpty());
    }

    private void resetTicks() {
        for (Row<T> r : rows) r.box().setSelected(r.now());
    }

    private void refresh() {
        int n = changes().size();
        apply.setDisable(n == 0);
        reset.setDisable(n == 0);
        String base = apply.getText().replaceAll(" \\(\\d+\\) \\]$", " ]");
        apply.setText(n == 0 ? base : base.replaceAll(" \\]$", " (" + n + ") ]"));
    }
}
