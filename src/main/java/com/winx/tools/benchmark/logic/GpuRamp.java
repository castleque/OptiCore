package com.winx.tools.benchmark.logic;

import com.winx.core.AppLog;

import static com.winx.core.L.tr;

/**
 * The graphics test's plan: more and more 3D objects until the picture can no longer keep 60
 * frames a second (a 60 Hz screen shows no more). The result is the biggest scene that
 * still held — a rough measure of the graphics card through DirectX, not a game benchmark.
 */
public final class GpuRamp {

    /** Frames a second the scene must keep to count as held. */
    public static final double HOLD_FPS = 55;
    public static final int START = 10;
    public static final int MAX = 6000;
    public static final double GROWTH = 1.35;
    /** Each step: this long to settle, then this long measured. */
    public static final long SETTLE_MS = 500;
    public static final long MEASURE_MS = 1000;

    /**
     * @param objects   biggest scene that held {@link #HOLD_FPS}
     * @param triangles in that scene
     * @param capped    true when even {@link #MAX} objects held: the card is faster than the test can show
     */
    public record Result(String time, String adapter, int objects, long triangles, double fpsAtLimit, boolean capped) {}

    private final int trianglesPerObject;
    private int count = START;
    private int held;
    private double heldFps;
    private boolean done;
    private boolean capped;
    private double lastFps;

    public GpuRamp(int trianglesPerObject) {
        this.trianglesPerObject = trianglesPerObject;
    }

    /** Objects to show now. */
    public int count() {
        return count;
    }

    public boolean done() {
        return done;
    }

    /** Feeds the measured frame rate of the current step; picks the next count or ends. */
    public void measured(double fps) {
        lastFps = fps;
        if (fps >= HOLD_FPS) {
            held = count;
            heldFps = fps;
            if (count >= MAX) {
                capped = true;
                done = true;
                return;
            }
            count = Math.min(MAX, Math.max(count + 1, (int) Math.ceil(count * GROWTH)));
        } else {
            done = true;
        }
    }

    public Result result(String time, String adapter) {
        return new Result(time, adapter, held, (long) held * trianglesPerObject, done && !capped ? lastFps : heldFps, capped);
    }

    /**
     * Name of the graphics card JavaFX draws with, e.g. "AMD Radeon 780M Graphics"; null when it
     * cannot be found (another pipeline, or a JavaFX version without these internals).
     */
    public static String adapterName() {
        try {
            Class<?> gp = Class.forName("com.sun.prism.GraphicsPipeline");
            Object pipeline = gp.getMethod("getPipeline").invoke(null);
            if (pipeline == null || !pipeline.getClass().getName().equals("com.sun.prism.d3d.D3DPipeline")) {
                if (pipeline != null && pipeline.getClass().getName().equals("com.sun.prism.es2.ES2Pipeline")) return "OpenGL";
                if (pipeline != null && com.winx.core.Os.LINUX) return tr("процессор, без видеокарты");
                return pipeline == null ? null : tr("программная отрисовка или не DirectX ({0})", pipeline.getClass().getSimpleName());
            }
            Class<?> screen = Class.forName("com.sun.glass.ui.Screen");
            Object main = screen.getMethod("getMainScreen").invoke(null);
            int ordinal = (int) pipeline.getClass().getMethod("getAdapterOrdinal", screen).invoke(pipeline, main);
            Class<?> infoClass = Class.forName("com.sun.prism.d3d.D3DDriverInformation");
            var ctor = infoClass.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object info = ctor.newInstance();
            var m = pipeline.getClass().getDeclaredMethod("nGetDriverInformation", int.class, infoClass);
            m.setAccessible(true);
            Object got = m.invoke(null, ordinal, info);
            if (got == null) return null;
            var field = infoClass.getField("deviceDescription");
            field.setAccessible(true); // the class is package-private
            String d = (String) field.get(got);
            return d == null || d.isBlank() ? null : d.strip();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            AppLog.info("Graphics adapter unknown: " + e);
            return null;
        }
    }
}
