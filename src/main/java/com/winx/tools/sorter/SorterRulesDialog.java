package com.winx.tools.sorter;

import com.winx.ui.components.Dialogs;
import com.winx.core.Settings;
import com.winx.tools.sorter.logic.SorterRules;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.winx.core.L.tr;

/** Editor for where files go: by name (checked first) and by extension (SRS FR-S12). */
final class SorterRulesDialog {

    private SorterRulesDialog() {}

    /** One editable "name → folder" line. */
    private record NameRow(HBox box, TextField pattern, TextField folder) {}

    /** Shows the editor. Returns true if the user saved changes into {@code settings}. */
    static boolean show(Window owner, Settings.Sorter settings) {
        boolean[] saved = {false};
        Stage stage = Dialogs.stage(owner, tr("Правила сортировки"));

        // ---- by name
        VBox nameBox = new VBox(6);
        List<NameRow> nameRows = new ArrayList<>();
        for (Settings.NameRule r : settings.nameRules) addNameRow(nameBox, nameRows, r.pattern, r.folder);
        Button addName = new Button(tr("[ + ДОБАВИТЬ ]"));
        addName.setOnAction(e -> addNameRow(nameBox, nameRows, "", "").pattern().requestFocus());
        Label nameHint = Dialogs.hint(tr("Сначала проверяются эти правила. * — любой текст. Например: Счёт*  →  Документы\\Счета"));

        // ---- by extension
        Map<String, TextField> fields = new LinkedHashMap<>();
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        fill(grid, fields, settings.rules != null ? settings.rules : SorterRules.defaults());
        Label extHint = Dialogs.hint(tr("Расширения через запятую, без точки. Остальные файлы — в «{0}», если это включено.", SorterRules.OTHER));

        VBox body = new VBox(10,
                section(tr("ПО ИМЕНИ")), nameHint, nameBox, addName,
                section(tr("ПО РАСШИРЕНИЮ")), extHint, grid);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(380);

        Label error = new Label();
        error.getStyleClass().add("secondary");
        error.managedProperty().bind(error.textProperty().isNotEmpty());

        Button reset = new Button(tr("[ ПО УМОЛЧАНИЮ ]"));
        reset.setOnAction(e -> {
            grid.getChildren().clear();
            fields.clear();
            fill(grid, fields, SorterRules.defaults());
            nameBox.getChildren().clear();
            nameRows.clear();
        });
        Button cancel = new Button(tr("[ ОТМЕНА ]"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Button save = new Button(tr("[ СОХРАНИТЬ ]"));
        save.getStyleClass().add("primary");
        save.setOnAction(e -> {
            List<Settings.NameRule> byName = new ArrayList<>();
            for (NameRow row : nameRows) {
                String pattern = row.pattern().getText().trim();
                String folderText = row.folder().getText().trim();
                if (pattern.isEmpty() && folderText.isEmpty()) continue;
                String folder = SorterRules.cleanFolder(folderText);
                if (pattern.isEmpty() || folder == null) {
                    error.setText(tr("[ !! ] Проверьте правило «{0} → {1}»: нужны имя и папка внутри сортируемой, без : * ? \" < > |", pattern, folderText));
                    return;
                }
                byName.add(new Settings.NameRule(pattern, folder));
            }
            LinkedHashMap<String, List<String>> rules = new LinkedHashMap<>();
            fields.forEach((category, field) -> rules.put(category, parse(field.getText())));
            settings.rules = rules.equals(SorterRules.defaults()) ? null : rules;
            settings.nameRules = byName;
            saved[0] = true;
            stage.close();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, reset, spacer, cancel, save);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(Dialogs.title(tr("ПРАВИЛА СОРТИРОВКИ")), scroll, error, actions);
        Dialogs.showAndWait(stage, owner, root, 660);
        return saved[0];
    }

    private static Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("section-title");
        return l;
    }

    /** Adds a row "name pattern → folder". */
    private static NameRow addNameRow(VBox box, List<NameRow> rows, String pattern, String folder) {
        TextField p = new TextField(pattern);
        p.setPromptText(tr("Счёт*"));
        p.setPrefWidth(200);
        TextField f = new TextField(folder);
        f.setPromptText(tr("Документы\\Счета"));
        HBox.setHgrow(f, Priority.ALWAYS);
        Label arrow = new Label("→");
        arrow.getStyleClass().add("muted");
        Button remove = new Button("[ × ]");
        HBox line = new HBox(8, p, arrow, f, remove);
        line.setAlignment(Pos.CENTER_LEFT);
        NameRow row = new NameRow(line, p, f);
        remove.setOnAction(e -> {
            box.getChildren().remove(line);
            rows.remove(row);
        });
        rows.add(row);
        box.getChildren().add(line);
        return row;
    }

    /** Fills the table of categories and their extensions. */
    private static void fill(GridPane grid, Map<String, TextField> fields, Map<String, List<String>> rules) {
        int row = 0;
        for (Map.Entry<String, List<String>> e : rules.entrySet()) {
            Label name = new Label(e.getKey());
            name.setMinWidth(120);
            TextField field = new TextField(String.join(", ", e.getValue()));
            GridPane.setHgrow(field, Priority.ALWAYS);
            grid.addRow(row++, name, field);
            fields.put(e.getKey(), field);
        }
    }

    /** {@code "JPG, .png  gif,,"} → {@code [jpg, png, gif]}. */
    static List<String> parse(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String part : text.split("[,;\\s]+")) {
            String ext = SorterRules.normalize(part);
            if (!ext.isEmpty()) out.add(ext);
        }
        return new ArrayList<>(out);
    }
}
