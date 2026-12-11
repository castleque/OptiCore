package com.winx.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Left navigation: brand, main entries, a separator and secondary entries. */
public final class Sidebar extends VBox {

    /**
     * One navigation entry. {@code shortcut} is shown as a tooltip, may be null.
     * An entry without an id is a group caption («ОПТИМИЗАЦИЯ»); entries after it are indented.
     */
    public record Entry(String id, String title, String shortcut) {
        public static Entry section(String title) {
            return new Entry(null, title, null);
        }
    }

    private final ToggleGroup group = new ToggleGroup();
    private final Map<String, ToggleButton> buttons = new LinkedHashMap<>();

    public Sidebar(List<Entry> main, List<Entry> secondary, String version, Consumer<String> onSelect) {
        getStyleClass().add("sidebar");

        ImageView mark = new ImageView(Logo.icon(18));
        Label name = new Label("OPTICORE");
        name.getStyleClass().add("brand-name");
        Label ver = new Label(version);
        ver.getStyleClass().addAll("muted", "small");
        HBox brand = new HBox(8, mark, name, ver);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("sidebar-brand");
        getChildren().add(brand);

        boolean inSection = false;
        for (Entry e : main) {
            if (e.id() == null) {
                Label caption = new Label(e.title());
                caption.getStyleClass().add("sidebar-section");
                caption.setMaxWidth(Double.MAX_VALUE);
                getChildren().add(caption);
                inSection = true;
            } else {
                ToggleButton b = button(e);
                if (inSection) b.getStyleClass().add("sidebar-subitem");
                getChildren().add(b);
            }
        }

        Region sep = new Region();
        sep.getStyleClass().add("sidebar-separator");
        VBox.setMargin(sep, new javafx.geometry.Insets(10, 16, 10, 16));
        getChildren().add(sep);

        secondary.forEach(e -> getChildren().add(button(e)));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        long count = main.stream().filter(e -> e.id() != null).count();
        Label hint = new Label("CTRL+1.." + Math.min(count, 5) + "  ·  ESC");
        hint.getStyleClass().add("sidebar-hint");
        getChildren().addAll(spacer, hint);

        group.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                // clicking the active entry must not leave nothing selected
                group.selectToggle(old);
                return;
            }
            buttons.forEach((id, b) -> b.setText((b == now ? "> " : "  ") + b.getUserData()));
            buttons.entrySet().stream().filter(en -> en.getValue() == now).findFirst()
                    .ifPresent(en -> onSelect.accept(en.getKey()));
        });
    }

    public void select(String id) {
        ToggleButton b = buttons.get(id);
        if (b != null) {
            b.setSelected(true);
        }
    }

    private ToggleButton button(Entry e) {
        ToggleButton b = new ToggleButton("  " + e.title());
        b.setUserData(e.title());
        b.setToggleGroup(group);
        b.getStyleClass().setAll("sidebar-item");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setFocusTraversable(false);
        if (e.shortcut() != null) {
            b.setTooltip(new Tooltip(e.shortcut()));
        }
        buttons.put(e.id(), b);
        return b;
    }
}
