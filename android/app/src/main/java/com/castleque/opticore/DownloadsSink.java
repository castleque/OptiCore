package com.castleque.opticore;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import com.winx.tools.transfer.proto.Sink;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/** Received files in Download/OptiCore. Other apps see a file only when it is complete. */
final class DownloadsSink implements Sink {

    private final ContentResolver files;

    DownloadsSink(Context c) {
        files = c.getContentResolver();
    }

    @Override
    public Target create(String path, long size, long modified) throws IOException {
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        String folder = Environment.DIRECTORY_DOWNLOADS + "/OptiCore" + (slash > 0 ? "/" + path.substring(0, slash) : "");
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
        v.put(MediaStore.MediaColumns.MIME_TYPE, type(name));
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        if (size > 0) v.put(MediaStore.MediaColumns.SIZE, size);
        Uri uri = files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("not created");
        OutputStream raw;
        try {
            raw = files.openOutputStream(uri);
            if (raw == null) throw new IOException("not opened");
        } catch (IOException | RuntimeException e) {
            files.delete(uri, null, null);
            throw e;
        }
        OutputStream out = new BufferedOutputStream(raw, 1 << 20);
        return new Target() {
            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public Object finish() throws IOException {
                out.close();
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                if (files.update(uri, done, null, null) != 1) throw new IOException("not finished");
                return uri;
            }

            @Override
            public void abort() {
                try {
                    out.close();
                } catch (IOException e) {
                    // it is deleted anyway
                }
                files.delete(uri, null, null);
            }
        };
    }

    private static String type(String name) {
        int dot = name.lastIndexOf('.');
        String t = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        return t == null ? "application/octet-stream" : t;
    }
}
