package com.winx.tools.transfer.proto;

import java.io.IOException;
import java.io.InputStream;

/** A file to send. */
public interface Source {

    /** Name, or "folder/name" for a file of a folder. */
    String path();

    /** -1 when unknown. */
    long size();

    /** Time of the last change in milliseconds; 0 when unknown. */
    long modified();

    InputStream open() throws IOException;
}
