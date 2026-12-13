package com.winx.tools.sorter;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;
import com.winx.tools.sorter.logic.LeftoverFinder;

import java.nio.file.Files;
import java.util.List;

import static com.winx.core.L.tr;

/** Sends files to the Windows Recycle Bin, so the user can still restore them. */
final class RecycleBin {

    record Result(int moved, long bytes, int failed) {}

    private RecycleBin() {}

    /** Moves the files to the recycle bin one by one. A file that has disappeared is not an error. */
    static Result moveAll(List<LeftoverFinder.FileInfo> files, ProgressListener l, CancellationToken t) {
        int moved = 0;
        int failed = 0;
        long bytes = 0;
        for (int i = 0; i < files.size(); i++) {
            if (t.isCancelled()) break;
            LeftoverFinder.FileInfo f = files.get(i);
            l.progress((double) i / files.size(), f.path().getFileName().toString());
            if (!Files.exists(f.path())) {
                l.log(Level.SKIP, tr("{0} — файл исчез", f.path().getFileName()));
                continue;
            }
            if (com.winx.core.RecycleBinApi.moveToTrash(f.path())) {
                moved++;
                bytes += f.size();
                l.log(Level.OK, tr("{0} → Корзина", f.path().getFileName()));
            } else {
                failed++;
                l.log(Level.ERROR, tr("{0} — не удалось (занят другой программой?)", f.path().getFileName()));
            }
        }
        l.progress(1, "");
        return new Result(moved, bytes, failed);
    }
}
