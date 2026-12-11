package com.winx;

/**
 * Plain {@code main} that does not extend {@code Application}. Lets WINX start from a
 * regular classpath (IDE run button, jpackage) without JavaFX module-path flags.
 */
public final class Launcher {

    private Launcher() {}

    public static void main(String[] args) {
        // Scheduled automatic sort: no window, no JavaFX, exits when done.
        if (java.util.Arrays.asList(args).contains(com.winx.tools.sorter.logic.SortSchedule.AUTO_SORT_FLAG)) {
            com.winx.tools.sorter.AutoSort.run();
            System.exit(0);
        }
        if (java.util.Arrays.asList(args).contains(com.winx.tools.cleaner.AutoClean.FLAG)) {
            com.winx.tools.cleaner.AutoClean.run();
            System.exit(0);
        }
        App.main(args);
    }
}
