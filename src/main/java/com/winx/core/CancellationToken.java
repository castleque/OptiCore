package com.winx.core;

import java.util.concurrent.CancellationException;

/** Cooperative cancellation flag checked by long-running logic. */
public final class CancellationToken {

    private volatile boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Call this inside loops; stops the job with a {@link CancellationException}. */
    public void throwIfCancelled() {
        if (cancelled) {
            throw new CancellationException("Cancelled by user");
        }
    }
}
