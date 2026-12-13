package com.winx.tools.preview;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.tools.preview.PreviewWindow.Shown;
import com.winx.tools.preview.logic.MediaPlayer;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.Dimension2D;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;

import static com.winx.core.L.tr;

/** A video or a song with a play button, a position bar and loudness. */
final class MediaView {

    private final AppContext ctx;
    private final ImageView picture = new ImageView();
    private PixelBuffer<ByteBuffer> pixels;
    /** Handed over from the video thread; the UI thread takes the newest. */
    private byte[] waiting;
    private int waitingWidth;
    private int waitingHeight;
    private boolean scheduled;

    MediaView(AppContext ctx) {
        this.ctx = ctx;
    }

    /** Called by the player on its own thread. */
    synchronized void frame(byte[] bgra, int width, int height) {
        if (waiting == null || waiting.length != bgra.length) waiting = new byte[bgra.length];
        System.arraycopy(bgra, 0, waiting, 0, bgra.length);
        waitingWidth = width;
        waitingHeight = height;
        if (!scheduled) {
            scheduled = true;
            Platform.runLater(this::draw);
        }
    }

    /** Puts the newest frame on the screen. Frames that were not drawn in time are simply replaced by it. */
    private synchronized void draw() {
        scheduled = false;
        if (pixels == null || pixels.getWidth() != waitingWidth || pixels.getHeight() != waitingHeight) {
            pixels = new PixelBuffer<>(waitingWidth, waitingHeight, ByteBuffer.allocateDirect(waiting.length), PixelFormat.getByteBgraPreInstance());
            picture.setImage(new WritableImage(pixels));
        }
        pixels.updateBuffer(b -> {
            b.getBuffer().clear();
            b.getBuffer().put(waiting).flip();
            return null;
        });
    }

    /** Builds the player: the video or the cover, the line of time, the buttons and the volume. */
    Shown show(Path file, MediaPlayer player, Image cover) {
        StackPane screen = new StackPane();
        screen.setMinSize(0, 0);
        screen.setPrefSize(0, 0);
        if (player.hasVideo()) {
            screen.getChildren().add(picture);
            fitInto(picture, screen);
        } else {
            VBox song = new VBox(18);
            song.setAlignment(Pos.CENTER);
            if (cover != null) {
                ImageView c = new ImageView(cover);
                c.setPreserveRatio(true);
                c.setFitHeight(240);
                song.getChildren().add(c);
            }
            String n = file.getFileName().toString();
            Label title = new Label(n.lastIndexOf('.') > 0 ? n.substring(0, n.lastIndexOf('.')) : n);
            title.getStyleClass().addAll("bright", "file-name");
            title.setWrapText(true);
            song.getChildren().add(title);
            screen.getChildren().add(song);
        }

        Button play = new Button();
        play.setFocusTraversable(false);
        play.setMinWidth(90);
        play.getStyleClass().add("primary");
        Runnable toggle = () -> {
            if (player.playing()) player.pause();
            else player.play();
        };
        play.setOnAction(e -> toggle.run());
        screen.setOnMouseClicked(e -> toggle.run());

        double total = Math.max(1, player.durationUs());
        Slider position = new Slider(0, total, 0);
        position.setFocusTraversable(false);
        HBox.setHgrow(position, Priority.ALWAYS);
        boolean[] ours = new boolean[1];
        position.valueProperty().addListener((o, a, v) -> {
            if (!ours[0] && !position.isValueChanging()) player.seek(v.longValue());
        });
        position.valueChangingProperty().addListener((o, a, moving) -> {
            if (!moving) player.seek((long) position.getValue());
        });
        Label time = new Label();
        time.getStyleClass().addAll("muted", "small");
        time.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        Slider volume = new Slider(0, 1, ctx.settings().preview.volume);
        volume.setFocusTraversable(false);
        volume.setPrefWidth(90);
        volume.setMinWidth(90);
        volume.setDisable(!player.hasAudio());
        volume.valueProperty().addListener((o, a, v) -> {
            player.volume(v.doubleValue());
            ctx.settings().preview.volume = v.doubleValue();
        });
        Label loud = new Label(tr("Громкость"));
        loud.getStyleClass().addAll("muted", "small");
        loud.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox controls = new HBox(12, play, position, time, loud, volume);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setPadding(new Insets(8, 14, 8, 14));

        AnimationTimer tick = new AnimationTimer() {
            @Override
            public void handle(long now) {
                play.setText(player.playing() ? tr("[ ПАУЗА ]") : "[ ▶ ]");
                if (position.isValueChanging()) return;
                long at = player.position();
                time.setText(clock(at) + " / " + clock(player.durationUs()));
                ours[0] = true;
                position.setValue(at);
                ours[0] = false;
            }
        };

        BorderPane box = new BorderPane(screen);
        box.setBottom(controls);
        player.volume(ctx.settings().preview.volume);
        player.start();
        player.play();
        tick.start();
        Dimension2D size = player.hasVideo() ? new Dimension2D(player.width(), player.height() + 52) : new Dimension2D(700, cover == null ? 300 : 440);
        return new Shown(box, clock(player.durationUs()), size, () -> {
            tick.stop();
            player.close();
            ctx.saveSettings();
        });
    }

    private static void fitInto(ImageView v, StackPane box) {
        v.setPreserveRatio(true);
        v.setSmooth(true);
        v.fitWidthProperty().bind(box.widthProperty());
        v.fitHeightProperty().bind(box.heightProperty());
    }

    private static String clock(long us) {
        return Format.duration(Duration.ofMillis(us / 1000));
    }
}
