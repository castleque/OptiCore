package com.winx.tools.transfer.proto;

import java.io.IOException;
import java.io.OutputStream;

/** Where received files go. */
public interface Sink {

    /** @param path already cleaned: see {@link SafeName} */
    Target create(String path, long size, long modified) throws IOException;

    interface Target {

        OutputStream out();

        /** The whole file is here. @return what to open it by */
        Object finish() throws IOException;

        /** Nothing may remain of the file. */
        void abort();
    }
}
