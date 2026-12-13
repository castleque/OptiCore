package com.winx.tools.cleaner;

import com.winx.core.CancellationToken;
import com.winx.core.Privileges;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.tools.cleaner.logic.CleanCatalog;
import com.winx.tools.cleaner.logic.CleanCategory;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.tools.tweaks.logic.AdminScript;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans one [ADMIN] category without restarting the whole program: OptiCore.exe starts a second time
 * with administrator rights and no window, cleans by the same rules and prints what it did.
 */
public final class AdminClean {

    public static final String FLAG = "--clean-only=";
    private static final String AGE = "--min-age=";
    private static final Pattern REPORT = Pattern.compile("cleaned (\\d+) (\\d+) (\\d+)");

    /** @param report null when it did not work; nothing was cleaned when declined */
    record Result(boolean declined, Report report) {}

    record Report(long freed, long deleted, long skipped) {}

    private AdminClean() {}

    // ------------------------------------------------------------------ with administrator rights

    /** @return what to print; only the known [ADMIN] categories are accepted */
    public static String run(List<String> args) {
        Settings.Cleaner s = new Settings().cleaner;
        CleanCategory chosen = null;
        for (String a : args) {
            if (a.startsWith(AGE) && a.substring(AGE.length()).matches("\\d{1,4}")) s.minAgeHours = Integer.parseInt(a.substring(AGE.length()));
            if (a.startsWith(FLAG)) chosen = category(a.substring(FLAG.length()));
        }
        if (chosen == null) return "unknown category";
        if (!Privileges.isAdmin()) return "no rights";
        return clean(CleanerTool.cleaner(s, true, Clock.systemDefaultZone()), chosen);
    }

    static String clean(Cleaner cleaner, CleanCategory c) {
        CancellationToken t = new CancellationToken();
        Cleaner.CleanResult r = cleaner.clean(cleaner.scan(List.of(c), ProgressListener.NONE, t), ProgressListener.NONE, t);
        return "cleaned " + r.freedBytes() + " " + r.deletedFiles() + " " + r.skippedFiles();
    }

    static CleanCategory category(String id) {
        return CleanCatalog.all().stream().filter(c -> c.id().equals(id) && c.admin()).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ the window's side

    static String command(String exe, CleanCategory c, int minAgeHours) {
        return "\"" + exe + "\" " + FLAG + c.id() + " " + AGE + minAgeHours;
    }

    static Result start(AdminScript admin, String exe, CleanCategory c, int minAgeHours) throws IOException, InterruptedException {
        if (com.winx.core.Os.LINUX) return startLinux(exe, c, minAgeHours);
        Path out = Files.createTempFile("opticore-clean-", ".txt");
        try {
            AdminScript.Result r = admin.runEach(List.of(AdminScript.toFile(command(exe, c, minAgeHours), out)));
            return new Result(r.declined(), r.declined() ? null : parse(Files.readString(out, StandardCharsets.ISO_8859_1)));
        } finally {
            Files.deleteIfExists(out);
        }
    }

    /** Linux: the system asks for the password itself (polkit). */
    private static Result startLinux(String exe, CleanCategory c, int minAgeHours) throws IOException, InterruptedException {
        Process p = com.winx.core.Os.command("pkexec", exe, FLAG + c.id(), AGE + minAgeHours).redirectErrorStream(true).start();
        String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = p.waitFor();
        boolean declined = code == 126 || code == 127; // the window was closed, or the password was wrong
        return new Result(declined, declined ? null : parse(text));
    }

    static Report parse(String text) {
        Matcher m = REPORT.matcher(text);
        return m.find() ? new Report(Long.parseLong(m.group(1)), Long.parseLong(m.group(2)), Long.parseLong(m.group(3))) : null;
    }
}
