package com.winx.core;

/**
 * How tool logic reports progress to the UI. Logic classes only see this interface
 * and never touch JavaFX; the UI adapter throttles updates.
 */
public interface ProgressListener {

    enum Level { OK, WARN, ERROR, SKIP, INFO }

    /**
     * @param fraction 0..1, or a negative value when progress is unknown
     * @param step     short description of the current step, e.g. "CPU · MULTI"
     */
    void progress(double fraction, String step);

    /** One console line, e.g. {@code log(OK, "report.pdf → Документы")}. */
    void log(Level level, String message);

    ProgressListener NONE = new ProgressListener() {
        @Override public void progress(double fraction, String step) {}
        @Override public void log(Level level, String message) {}
    };
}
