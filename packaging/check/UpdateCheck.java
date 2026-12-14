package com.winx.update;

import com.winx.core.AppLog;
import com.winx.core.AppPaths;
import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Used only by check-linux.sh: takes the place of the main class in a packaged OptiCore and goes through
 * an update from a server on the same computer. Arguments: address of the server, file for the result.
 */
public final class UpdateCheck {

    public static void main(String[] args) throws Exception {
        if (args[0].startsWith(Installer.FINISH_FLAG)) {
            Installer.finish(args[0]);
            System.exit(0);
        }
        if (args[0].startsWith("--")) { // the new version was started
            new Installer().cleanUpLater();
            Thread.sleep(5000);
            Files.writeString(Path.of(System.getenv("UPDATE_RESULT")), String.join(" ", args));
            System.exit(0);
        }
        AppLog.init(AppPaths.fromEnvironment());
        Updater u = new Updater(args[0] + "/api", args[0] + "/raw", args[0] + "/dl/", "12.0");
        u.ask();
        Installer i = new Installer();
        System.out.println(i.kind() + " " + u.state() + " " + Arrays.toString(args));
        Installer.NextStart next = i.prepare(u.release(), AppPaths.fromEnvironment().dataDir(), ProgressListener.NONE, new CancellationToken(), () -> { });
        System.out.println("started " + next.go());
        System.exit(0);
    }
}
