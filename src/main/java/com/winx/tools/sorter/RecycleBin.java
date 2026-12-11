package com.winx.tools.sorter;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;
import com.winx.tools.sorter.logic.LeftoverFinder;

import java.nio.file.Files;
import java.util.List;

/** Sends files to the Windows Recycle Bin, so the user can still restore them. */
final class RecycleBin {

    record Result(int moved, long bytes, int failed) {}

    private RecycleBin() {}

    static Result moveAll(List<LeftoverFinder.FileInfo> files, ProgressListener l, CancellationToken t) {
        int moved = 0;
        int failed = 0;
        long bytes = 0;
        for (int i = 0; i < files.size(); i++) {
            if (t.isCancelled()) break;
            LeftoverFinder.FileInfo f = files.get(i);
            l.progress((double) i / files.size(), f.path().getFileName().toString());
            if (!Files.exists(f.path())) {
                l.log(Level.SKIP, f.path().getFileName() + " — файл исчез");
                continue;
            }
            if (com.winx.core.RecycleBinApi.moveToTrash(f.path())) {
                moved++;
                bytes += f.size();
                l.log(Level.OK, f.path().getFileName() + " → Корзина");
            } else {
                failed++;
                l.log(Level.ERROR, f.path().getFileName() + " — не удалось (занят другой программой?)");
            }
        }
        l.progress(1, "");
        return new Result(moved, bytes, failed);
    }
}
