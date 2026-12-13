package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.TaskRunner;
import com.winx.core.ProgressListener;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.GpuRamp;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.animation.AnimationTimer;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Sphere;
import javafx.scene.transform.Rotate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * «Графика»: a rough test of the graphics card. More and more lit 3D spheres turn on screen until
 * it can no longer draw 60 frames a second. Runs through DirectX like games do, but JavaFX is not a
 * game engine: the number is good for comparing this PC with itself, not for game FPS.
 */
final class GpuPane extends VBox {

    /** Sphere with 64 divisions: about 64 × 64 triangles. */
    private static final int DIVISIONS = 64;
    private static final int TRIANGLES = DIVISIONS * DIVISIONS;

    private final AppContext ctx;
    private final Consumer<Boolean> onBusy;
    private final Button run = new Button(tr("[ ЗАПУСТИТЬ ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Label status = new Label();
    private final Label adapter = new Label();
    private final StackPane stage3d = new StackPane();
    private final VBox resultBox = new VBox();
    private final Group world = new Group();
    private final Rotate spin = new Rotate(0, Rotate.Y_AXIS);
    private final PhongMaterial material = new PhongMaterial(Color.gray(0.85));

    private AnimationTimer timer;
    private volatile boolean cancelled;
    private CompletableFuture<GpuRamp.Result> done;

    GpuPane(AppContext ctx, Consumer<Boolean> onBusy) {
        super(12);
        this.ctx = ctx;
        this.onBusy = onBusy;
        Label about = new Label(tr("Грубая проверка видеокарты: на экране всё больше освещённых 3D-шаров, пока картинка не перестанет успевать 60 кадров в секунду. Результат — сколько шаров (и треугольников) держит видеокарта. Подходит, чтобы сравнивать этот компьютер с самим собой, а не для FPS в играх. До 40 секунд."));
        about.getStyleClass().addAll("muted", "small");
        about.setWrapText(true);
        adapter.getStyleClass().add("secondary");
        adapter.setWrapText(true);
        run.getStyleClass().add("primary");
        run.setOnAction(e -> start());
        stop.setOnAction(e -> cancelled = true);
        stop.setVisible(false);
        stop.managedProperty().bind(stop.visibleProperty());
        for (Button b : List.of(run, stop)) b.setMinWidth(Region.USE_PREF_SIZE);
        status.getStyleClass().add("result-line");
        status.setWrapText(true);
        HBox row = new HBox(14, run, stop, status);
        row.setAlignment(Pos.CENTER_LEFT);
        stage3d.setMinHeight(320);
        stage3d.setPrefHeight(320);
        stage3d.getStyleClass().add("notice-row");
        stage3d.setManaged(false);
        stage3d.setVisible(false);
        getChildren().addAll(about, adapter, row, stage3d, resultBox);
        if (!Platform.isSupported(ConditionalFeature.SCENE3D)) {
            run.setDisable(true);
            status.setText(tr("[ -- ] 3D-графика недоступна: JavaFX работает без видеокарты (программная отрисовка)."));
        }
        List<GpuRamp.Result> saved = new BenchHistory(ctx.paths().historyFile()).gpu();
        if (!saved.isEmpty()) show(saved.get(saved.size() - 1), saved.size() > 1 ? saved.get(saved.size() - 2) : null);
    }

    void opened() {
        if (adapter.getText().isEmpty()) {
            String a = GpuRamp.adapterName();
            adapter.setText(com.winx.core.Os.LINUX ? tr("Рисует: {0}.", a == null ? tr("неизвестно") : a) : tr("Рисует: {0}. В ноутбуке с двумя видеокартами Windows сама выбирает, на какой запускать программу; чтобы проверить отдельную: Параметры → Система → Дисплей → Графика → OptiCore → «Высокая производительность», затем перезапустите OptiCore.", a == null ? tr("неизвестно") : a));
        }
    }

    private void start() {
        cancelled = false;
        done = new CompletableFuture<>();
        TaskRunner.Job<GpuRamp.Result> job = (l, t) -> {
            while (!done.isDone()) {
                if (t.isCancelled()) cancelled = true;
                Thread.sleep(100);
            }
            return done.join();
        };
        CompletableFuture<GpuRamp.Result> f;
        try {
            f = ctx.taskRunner().submit(tr("Графика"), true, job, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), tr("Подождите"), e.getMessage());
            return;
        }
        busy(true);
        resultBox.getChildren().clear();
        world.getChildren().clear();
        GpuRamp ramp = new GpuRamp(TRIANGLES);
        // a fixed size: a SubScene that is 0 wide for a moment cannot get its texture and fails every frame
        double width = Math.max(400, Math.min(1200, getWidth() > 0 ? getWidth() - 30 : 800));
        SubScene sub = new SubScene(new Group(world, new AmbientLight(Color.gray(0.25)), light()), width, 300, true, SceneAntialiasing.DISABLED);
        sub.setFill(Color.BLACK);
        PerspectiveCamera cam = new PerspectiveCamera(true);
        cam.setFarClip(5000);
        cam.setTranslateZ(-260);
        sub.setCamera(cam);
        world.getTransforms().setAll(spin);
        stage3d.getChildren().setAll(sub);
        fill(ramp.count());

        String adapterName = GpuRamp.adapterName();
        timer = new AnimationTimer() {
            long stepStart = -1;
            long measureFrom;
            int frames;

            @Override
            public void handle(long now) {
                spin.setAngle(spin.getAngle() + 0.6);
                if (stepStart < 0) {
                    stepStart = now;
                    measureFrom = now + GpuRamp.SETTLE_MS * 1_000_000;
                    frames = 0;
                    return;
                }
                if (cancelled) {
                    finish(null);
                    return;
                }
                if (now < measureFrom) return;
                frames++;
                double sec = (now - measureFrom) / 1e9;
                if (sec * 1000 < GpuRamp.MEASURE_MS) return;
                double fps = frames / sec;
                ramp.measured(fps);
                status.setText(tr("ИДЁТ · шаров {0} · {1} кадр/с", world.getChildren().size(), Math.round(fps)));
                if (ramp.done()) {
                    finish(ramp.result(Instant.now().toString(), adapterName == null ? "" : adapterName));
                    return;
                }
                fill(ramp.count());
                stepStart = -1;
            }
        };
        timer.start();
        f.whenComplete((r, err) -> Platform.runLater(() -> {
            busy(false);
            stage3d.getChildren().clear();
            world.getChildren().clear();
            stage3d.setManaged(false);
            stage3d.setVisible(false);
            if (err != null || r == null) {
                status.setText(tr("[ -- ] Остановлено."));
                return;
            }
            BenchHistory h = new BenchHistory(ctx.paths().historyFile());
            List<GpuRamp.Result> before = h.gpu();
            h.add(r);
            status.setText(tr("[ OK ] Готово."));
            ctx.actionLog().append("benchmark", tr("Графика: {0} шаров при 60 кадр/с", r.objects()));
            show(r, before.isEmpty() ? null : before.get(before.size() - 1));
        }));
    }

    private void finish(GpuRamp.Result r) {
        timer.stop();
        if (r == null) done.completeExceptionally(new java.util.concurrent.CancellationException());
        else done.complete(r);
    }

    private PointLight light() {
        PointLight p = new PointLight(Color.WHITE);
        p.setTranslateX(-80);
        p.setTranslateY(-80);
        p.setTranslateZ(-120);
        return p;
    }

    /** Spheres on a cube grid; the cube grows with the count so they stay in view. */
    private void fill(int n) {
        int side = (int) Math.ceil(Math.cbrt(n));
        double gap = 70.0 / Math.max(1, side);
        world.getChildren().clear();
        for (int i = 0; i < n; i++) {
            Sphere s = new Sphere(gap * 0.4, DIVISIONS);
            s.setMaterial(material);
            int x = i % side, y = i / side % side, z = i / side / side;
            s.setTranslateX((x - (side - 1) / 2.0) * gap);
            s.setTranslateY((y - (side - 1) / 2.0) * gap);
            s.setTranslateZ((z - (side - 1) / 2.0) * gap);
            world.getChildren().add(s);
        }
    }

    private void busy(boolean on) {
        onBusy.accept(on);
        run.setDisable(on);
        stop.setVisible(on);
        stage3d.setManaged(true);
        stage3d.setVisible(true);
    }

    /** Draws the result of the graphics test next to the previous one. */
    private void show(GpuRamp.Result r, GpuRamp.Result prev) {
        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(5);
        Label big = new Label(r.capped() ? tr("больше {0}", r.objects()) : String.valueOf(r.objects()));
        big.getStyleClass().add("summary-total");
        g.addRow(0, muted(tr("ШАРОВ ПРИ 60 КАДР/С")), big);
        g.addRow(1, muted(tr("ТРЕУГОЛЬНИКОВ")), sec(String.format(java.util.Locale.ROOT, "%,d", r.triangles()).replace(',', ' ')
                + (r.capped() ? tr(" — видеокарта быстрее, чем может показать этот тест") : "")));
        g.addRow(2, muted(tr("ВИДЕОКАРТА")), sec(r.adapter().isEmpty() ? tr("неизвестно") : r.adapter()));
        g.addRow(3, muted(tr("КОГДА")), sec(BenchmarkTool.when(r.time())));
        if (prev != null && prev.objects() > 0) {
            g.addRow(4, muted(tr("ПРОШЛЫЙ РАЗ")), sec(tr("{0} шаров ({1}){2}", prev.objects(), BenchmarkTool.diff(r.objects(), prev.objects()), prev.adapter().equals(r.adapter()) ? "" : tr(" — на другой видеокарте"))));
        }
        Label note = new Label(tr("Грубая оценка: не сравнивайте с играми и с чужими результатами. Если число намного меньше обычного — проверьте, на какой видеокарте запущен OptiCore, и не стоит ли экономия энергии."));
        note.getStyleClass().addAll("muted", "small");
        note.setWrapText(true);
        resultBox.getChildren().setAll(new Panel(tr("Графика"), g, note));
    }

    private static Label muted(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("muted");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static Label sec(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("secondary");
        l.setWrapText(true);
        return l;
    }
}
