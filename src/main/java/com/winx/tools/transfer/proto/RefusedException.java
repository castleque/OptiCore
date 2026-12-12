package com.winx.tools.transfer.proto;

import java.io.IOException;

/** The other device answered that it will not connect. */
public final class RefusedException extends IOException {

    /** True: connected to another computer now. False: it does not remember this pairing. */
    public final boolean busy;

    RefusedException(boolean busy) {
        super(busy ? "busy" : "not paired");
        this.busy = busy;
    }
}
