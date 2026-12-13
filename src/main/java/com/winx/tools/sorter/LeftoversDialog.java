package com.winx.tools.sorter;

import com.winx.ui.components.Dialogs;
import com.winx.core.Format;
import com.winx.tools.sorter.logic.LeftoverFinder;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * Shows duplicates and old installers found in the sorted folder, all ticked; the user
 * unticks what to keep and sends the rest to the Recycle Bin (nothing is erased).
 */
final class LeftoversDialog {

    /** More lines would make the dialog slow and useless; the biggest come first anyway. */
    private static final int MAX_LINES = 300;

    private LeftoversDialog() {}

    /** Returns the files the user chose to send to the Recycle Bin (empty if cancelled). */
    static List<LeftoverFinder.FileInfo> show(Window owner, Path folder, LeftoverFinder.Result result) {
        List<LeftoverFinder.FileInfo> chosen = new ArrayList<>();
        Stage stage = Dialogs.stage(owner, tr("Лишние файлы"));
        Map<CheckBox, LeftoverFinder.FileInfo> checks = new LinkedHashMap<>();

        VBox dupBox = new VBox(4);
        int lines = 0;
        for (LeftoverFinder.DuplicateGroup g : result.duplicates()) {
            for (LeftoverFinder.FileInfo f : g.extra()) {
                if (lines++ >= MAX_LINES) break;
                CheckBox cb = new CheckBox(rel(folder, f.path()) + "  ·  " + Format.bytes(f.size()));
                cb.setSelected(true);
                Label same = new Label(tr("    копия «{0}» — она останется", rel(folder, g.keep().path())));
                same.getStyleClass().addAll("muted", "small");
                dupBox.getChildren().addAll(cb, same);
                checks.put(cb, f);
            }
        }
        VBox oldBox = new VBox(4);
        Instant now = Instant.now();
        for (LeftoverFinder.FileInfo f : result.oldInstallers()) {
            if (lines++ >= MAX_LINES) break;
            long days = Duration.between(f.modified(), now).toDays();
            CheckBox cb = new CheckBox(tr("{0}  ·  {1}  ·  {2} дн.", rel(folder, f.path()), Format.bytes(f.size()), days));
            cb.setSelected(!checks.containsValue(f) && !result.lastCopy(f));
            if (checks.containsValue(f)) cb.setDisable(true); // already listed as a duplicate
            oldBox.getChildren().add(cb);
            checks.putIfAbsent(cb, f);
        }

        VBox body = new VBox(10);
        long dupCount = result.duplicates().stream().mapToLong(g -> g.extra().size()).sum();
        long dupBytes = result.duplicates().stream().mapToLong(LeftoverFinder.DuplicateGroup::extraBytes).sum();
        if (dupCount > 0) {
            body.getChildren().addAll(section(tr("ДУБЛИКАТЫ  ·  {0}  ·  {1}", dupCount, Format.bytes(dupBytes))),
                    Dialogs.hint(tr("Точные копии: содержимое совпадает до байта. Один экземпляр всегда остаётся.")),
                    dupBox);
        }
        if (!result.oldInstallers().isEmpty()) {
            body.getChildren().addAll(section(tr("СТАРЫЕ УСТАНОВЩИКИ  ·  {0}", result.oldInstallers().size())),
                    Dialogs.hint(tr("Скачаны больше {0} дней назад. Если программа уже установлена, установщик не нужен.", LeftoverFinder.INSTALLER_AGE.toDays())),
                    oldBox);
        }
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(Math.min(420, 60 + lines * 34));

        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.setCancelButton(true);
        close.setOnAction(e -> stage.close());
        Button trash = new Button();
        trash.getStyleClass().add("primary");
        Runnable refresh = () -> {
            long n = checks.keySet().stream().filter(c -> c.isSelected() && !c.isDisabled()).count();
            long bytes = checks.entrySet().stream().filter(e -> e.getKey().isSelected() && !e.getKey().isDisabled())
                    .mapToLong(e -> e.getValue().size()).sum();
            trash.setText(n == 0 ? tr("[ В КОРЗИНУ ]") : tr("[ В КОРЗИНУ {0} · {1} ]", n, Format.bytes(bytes)));
            trash.setDisable(n == 0);
        };
        checks.keySet().forEach(c -> c.selectedProperty().addListener((o, a, v) -> refresh.run()));
        refresh.run();
        trash.setOnAction(e -> {
            checks.forEach((c, f) -> {
                if (c.isSelected() && !c.isDisabled()) chosen.add(f);
            });
            stage.close();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, Dialogs.hint(tr("Из Корзины всё можно восстановить.")), spacer, close, trash);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(Dialogs.title(tr("ЛИШНИЕ ФАЙЛЫ")), scroll, actions);
        Dialogs.showAndWait(stage, owner, root, 680);
        return chosen;
    }

    private static Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("section-title");
        return l;
    }

    private static String rel(Path folder, Path p) {
        return p.startsWith(folder) ? folder.relativize(p).toString() : p.toString();
    }
}
