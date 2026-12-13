package com.winx.ui.components;

import com.winx.core.Format;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;

import static com.winx.core.L.tr;

/**
 * Large progress block shown while a long operation runs:
 * <pre>
 *   Раскладываю файлы…  12 из 28                      43%
 *   ■■■■■■■■■■■■□□□□□□□□□□□□□□□□
 *   Сейчас: отпуск.jpg  →  Изображения
 *   Осталось примерно 00:04                [ ОСТАНОВИТЬ ]
 * </pre>
 */
public final class TaskProgressPanel extends VBox {

    private final Label title = new Label();
    private final Label percent = new Label();
    private final SquareBar bar = new SquareBar();
    private final Label current = new Label();
    private final Label eta = new Label();
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));

    private String verb = "";
    private String stoppingText = tr("Останавливаю после текущего файла…");
    private int total;
    private long startedNs;

    /** The panel of a running job: name, percent, current step, time left and the stop button. */
    public TaskProgressPanel(Runnable onStop) {
        super(12);
        getStyleClass().addAll("panel", "task-progress");
        title.getStyleClass().add("task-progress-title");
        percent.getStyleClass().add("task-progress-title");
        current.getStyleClass().add("secondary");
        eta.getStyleClass().add("muted");
        current.setMaxWidth(Double.MAX_VALUE);
        stop.setMinWidth(Region.USE_PREF_SIZE);
        stop.setOnAction(e -> {
            stopping();
            onStop.run();
        });

        Region s1 = new Region();
        HBox.setHgrow(s1, Priority.ALWAYS);
        HBox head = new HBox(12, title, s1, percent);
        head.setAlignment(Pos.BASELINE_LEFT);

        Region s2 = new Region();
        HBox.setHgrow(s2, Priority.ALWAYS);
        HBox foot = new HBox(12, eta, s2, stop);
        foot.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(head, bar, current, foot);
    }

    /**
     * Resets the panel for a new operation.
     *
     * @param verb  what is happening, e.g. "Раскладываю файлы"
     * @param total number of items, or 0 if unknown (then no "N из M" is shown)
     */
    public void start(String verb, int total) {
        this.verb = verb;
        this.total = total;
        this.startedNs = System.nanoTime();
        stop.setDisable(false);
        update(total > 0 ? 0 : -1, "");
    }

    /** @param fraction 0..1 or negative for unknown; @param step the item being processed now */
    public void update(double fraction, String step) {
        if (fraction < 0) {
            title.setText(verb + "…");
            percent.setText("");
        } else {
            String count = total > 0 ? tr("  {0} из {1}", Math.min(total, Math.round(fraction * total)), total) : "";
            title.setText(verb + "…" + count);
            percent.setText(Format.percent(fraction));
        }
        bar.setProgress(fraction);
        current.setText(step == null || step.isBlank() ? " " : tr("Сейчас: {0}", step));
        eta.setText(etaText(fraction));
    }

    /** Text shown after [ ОСТАНОВИТЬ ] was pressed. */
    public void setStoppingText(String text) {
        stoppingText = text;
    }

    /** For work that Windows itself does and nothing can interrupt; call after {@link #start}. */
    public void cannotStop() {
        stop.setDisable(true);
    }

    /** Shown after stop was pressed: the job ends at the next file. */
    private void stopping() {
        stop.setDisable(true);
        current.setText(stoppingText);
    }

    private String etaText(double fraction) {
        double elapsed = (System.nanoTime() - startedNs) / 1e9;
        if (fraction < 0.05 || fraction >= 1 || elapsed < 1) return " ";
        long left = Math.round(elapsed * (1 - fraction) / fraction);
        return tr("Осталось примерно {0}", Format.duration(Duration.ofSeconds(Math.max(1, left))));
    }
}
