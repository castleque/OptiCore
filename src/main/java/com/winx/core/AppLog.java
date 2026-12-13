package com.winx.core;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Technical error log ({@code opticore0.log}). Rotates at 1 MB and keeps 3 files.
 * This is for diagnostics; user-visible history goes to {@link ActionLog}.
 */
public final class AppLog {

    private static final int MAX_BYTES = 1024 * 1024;
    private static final int FILE_COUNT = 3;
    private static final Logger LOGGER = Logger.getLogger("com.winx");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private AppLog() {}

    /** Opens the technical log: a few files of limited size that replace each other, one line per event. */
    public static void init(AppPaths paths) {
        try {
            FileHandler handler = new FileHandler(paths.techLogPattern().toString(), MAX_BYTES, FILE_COUNT, true);
            handler.setEncoding("UTF-8");
            handler.setFormatter(new Formatter() {
                @Override
                public String format(LogRecord r) {
                    StringBuilder sb = new StringBuilder()
                            .append(LocalDateTime.now().format(TIME)).append("  ")
                            .append(r.getLevel()).append("  ")
                            .append(formatMessage(r)).append(System.lineSeparator());
                    if (r.getThrown() != null) {
                        java.io.StringWriter sw = new java.io.StringWriter();
                        r.getThrown().printStackTrace(new java.io.PrintWriter(sw));
                        sb.append(sw);
                    }
                    return sb.toString();
                }
            });
            LOGGER.setUseParentHandlers(false);
            LOGGER.addHandler(handler);
            LOGGER.setLevel(Level.INFO);
        } catch (IOException e) {
            System.err.println("WINX: cannot open log file: " + e.getMessage());
        }
    }

    public static void info(String message) {
        LOGGER.info(message);
    }

    public static void warn(String message) {
        LOGGER.warning(message);
    }

    public static void error(String message, Throwable t) {
        LOGGER.log(Level.SEVERE, message, t);
    }
}
