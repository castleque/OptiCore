package com.winx;

/**
 * Plain {@code main} that does not extend {@code Application}. Lets WINX start from a
 * regular classpath (IDE run button, jpackage) without JavaFX module-path flags.
 */
public final class Launcher {

    private Launcher() {}

    public static void main(String[] args) {
        java.util.List<String> all = java.util.Arrays.asList(args);
        // the helper of an update: puts the new version in place of the old one, starts it and ends
        for (String a : args) {
            if (!a.startsWith(com.winx.update.Installer.FINISH_FLAG)) continue;
            com.winx.update.Installer.finish(a);
            System.exit(0);
        }
        // setup.exe and "Installed apps": the wizard, not the program
        if (all.contains(com.winx.setup.Setup.SETUP_FLAG) || all.contains(com.winx.setup.Setup.UNINSTALL_FLAG)) {
            if (all.contains(com.winx.setup.Setup.QUIET_FLAG)) System.exit(com.winx.setup.SetupWizard.quiet(com.winx.setup.Setup.arguments(all)));
            javafx.application.Application.launch(com.winx.setup.SetupWizard.class, args);
            System.exit(0);
        }
        if (all.contains(com.winx.tools.sorter.logic.SortSchedule.AUTO_SORT_FLAG) || all.contains(com.winx.tools.cleaner.AutoClean.FLAG)) {
            com.winx.core.L.use(new com.winx.core.SettingsStore(com.winx.core.AppPaths.fromEnvironment().settingsFile()).load());
        }
        // Scheduled automatic sort: no window, no JavaFX, exits when done.
        if (java.util.Arrays.asList(args).contains(com.winx.tools.sorter.logic.SortSchedule.AUTO_SORT_FLAG)) {
            com.winx.tools.sorter.AutoSort.run();
            System.exit(0);
        }
        if (java.util.Arrays.asList(args).contains(com.winx.tools.cleaner.AutoClean.FLAG)) {
            com.winx.tools.cleaner.AutoClean.run();
            System.exit(0);
        }
        for (String a : args) {
            if (!a.startsWith(com.winx.tools.cleaner.AdminClean.FLAG)) continue;
            System.out.println(com.winx.tools.cleaner.AdminClean.run(all));
            System.exit(0);
        }
        App.main(args);
    }
}
