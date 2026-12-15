package com.winx.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Left navigation: brand, main entries, a separator and secondary entries. */
public final class Sidebar extends VBox {

    /**
     * One navigation entry. {@code shortcut} is shown as a tooltip, may be null.
     * A {@code section} is a group caption («ОПТИМИЗАЦИЯ»): entries after it are indented and fold away with it.
     */
    public record Entry(String id, String title, String shortcut, boolean section) {
        public Entry(String id, String title, String shortcut) {
            this(id, title, shortcut, false);
        }

        /** @param key stays the same in every language: it is what the settings remember */
        public static Entry section(String key, String title) {
            return new Entry(key, title, null, true);
        }
    }

    /** A caption and the entries under it. */
    private record Group(Label caption, VBox items, String title) {}

    private final ToggleGroup group = new ToggleGroup();
    private final Map<String, ToggleButton> buttons = new LinkedHashMap<>();
    private final Map<String, Group> groups = new LinkedHashMap<>();
    /** Which entry lies in which group. */
    private final Map<String, String> groupOf = new HashMap<>();
    private final Set<String> folded;
    private final Runnable foldedChanged;

    /**
     * @param folded keys of the sections that are folded; the sidebar changes it and calls {@code foldedChanged}
     */
    public Sidebar(List<Entry> main, List<Entry> secondary, String version, Consumer<String> onSelect, Set<String> folded, Runnable foldedChanged) {
        this.folded = folded;
        this.foldedChanged = foldedChanged;
        getStyleClass().add("sidebar");

        ImageView mark = Logo.small(18);
        Label name = new Label("OPTICORE");
        name.getStyleClass().add("brand-name");
        Label ver = new Label(version);
        ver.getStyleClass().addAll("muted", "small");
        HBox brand = new HBox(8, mark, name, ver);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("sidebar-brand");
        getChildren().add(brand);

        VBox items = new VBox();
        String section = null;
        for (Entry e : main) {
            if (e.section()) {
                Label caption = new Label();
                caption.getStyleClass().add("sidebar-section");
                caption.setMaxWidth(Double.MAX_VALUE);
                VBox under = new VBox();
                under.managedProperty().bind(under.visibleProperty());
                Group g = new Group(caption, under, e.title());
                groups.put(e.id(), g);
                String key = e.id();
                caption.setOnMouseClicked(m -> fold(key, !folded.contains(key)));
                show(key, g);
                items.getChildren().addAll(caption, under);
                section = e.id();
            } else {
                ToggleButton b = button(e);
                if (section != null) {
                    b.getStyleClass().add("sidebar-subitem");
                    groups.get(section).items().getChildren().add(b);
                    groupOf.put(e.id(), section);
                } else {
                    items.getChildren().add(b);
                }
            }
        }

        Region sep = new Region();
        sep.getStyleClass().add("sidebar-separator");
        VBox.setMargin(sep, new javafx.geometry.Insets(10, 16, 10, 16));
        items.getChildren().add(sep);

        secondary.forEach(e -> items.getChildren().add(button(e)));

        // in a low window the list scrolls instead of losing its last entries
        ScrollPane scroll = new ScrollPane(items);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFocusTraversable(false);
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        long count = main.stream().filter(e -> e.id() != null).count();
        Label hint = new Label("CTRL+1.." + Math.min(count, 5) + "  ·  ESC");
        hint.getStyleClass().add("sidebar-hint");
        VBox.setMargin(hint, new javafx.geometry.Insets(8, 0, 0, 0));
        getChildren().addAll(scroll, hint);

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
            String g = groupOf.get(id);
            if (g != null && folded.contains(g)) fold(g, false); // what is opened must be seen
            b.setSelected(true);
        }
    }

    /** Folds a section away or opens it, and remembers it. */
    void fold(String key, boolean away) {
        Group g = groups.get(key);
        if (g == null || folded.contains(key) == away) return;
        if (away) folded.add(key);
        else folded.remove(key);
        show(key, g);
        foldedChanged.run();
    }

    boolean folded(String key) {
        return folded.contains(key);
    }

    private void show(String key, Group g) {
        boolean away = folded.contains(key);
        g.caption().setText((away ? "[+] " : "[-] ") + g.title());
        g.items().setVisible(!away);
    }

    /** Gives an entry another text; {@code bright} makes it stand out. */
    public void rename(String id, String title, boolean bright) {
        ToggleButton b = buttons.get(id);
        b.setUserData(title);
        b.setText((b.isSelected() ? "> " : "  ") + title);
        b.getStyleClass().remove("sidebar-fresh");
        if (bright) b.getStyleClass().add("sidebar-fresh");
    }

    /** A button of the menu on the left. */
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
