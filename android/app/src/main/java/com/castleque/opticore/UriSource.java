package com.castleque.opticore;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import com.winx.tools.transfer.proto.Source;

import java.io.IOException;
import java.io.InputStream;

/** A file that another app or the file picker gave us. */
record UriSource(ContentResolver files, Uri uri, String path, long size, long modified) implements Source {

    @Override
    public InputStream open() throws IOException {
        return files.openInputStream(uri);
    }

    static UriSource of(ContentResolver files, Uri uri) {
        String name = null;
        long size = -1;
        long modified = 0;
        try (Cursor c = files.query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (n >= 0) name = c.getString(n);
                int s = c.getColumnIndex(OpenableColumns.SIZE);
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
                int d = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (d >= 0 && !c.isNull(d)) modified = c.getLong(d);
                int m = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
                if (modified == 0 && m >= 0 && !c.isNull(m)) modified = c.getLong(m) * 1000;
            }
        } catch (RuntimeException e) {
            // some apps give a file without its description
        }
        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment() == null ? "file" : uri.getLastPathSegment();
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(files.getType(uri));
            if (ext != null && name.indexOf('.') < 0) name += "." + ext;
        }
        // a wrong size would look like a broken file: 0 often means "not known"
        return new UriSource(files, uri, name.replace('/', '_'), size <= 0 ? -1 : size, modified);
    }
}
