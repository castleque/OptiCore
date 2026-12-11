package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * The server the internet test talks to (SRS 6.3). One instance is used by one thread
 * only, so an implementation may keep a single connection open.
 */
public interface SpeedTestBackend extends AutoCloseable {

    /** One tiny request; returns the round trip in nanoseconds. Throws when there is no answer in time. */
    long ping() throws IOException, InterruptedException;

    /**
     * Downloads {@code bytes} and reports every piece received.
     *
     * @param stop checked between pieces: true ends the transfer early
     * @return bytes actually received
     */
    long download(long bytes, LongConsumer received, BooleanSupplier stop) throws IOException, InterruptedException;

    /** Uploads up to {@code bytes} of zeros, reporting what was sent; {@code stop} ends it early. */
    long upload(long bytes, LongConsumer sent, BooleanSupplier stop) throws IOException, InterruptedException;

    /**
     * One packet of the game test: asks for {@code bytes} and completes with the round trip in
     * nanoseconds, or exceptionally after {@code timeoutMs}. May be called from one thread many
     * times without waiting for answers.
     */
    default java.util.concurrent.CompletableFuture<Long> probe(int bytes, long timeoutMs) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return ping();
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CompletionException(e);
            }
        }).orTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /** Makes a fresh backend for another thread. */
    SpeedTestBackend copy();

    @Override
    default void close() {}

    /** Convenience for loops: stop when cancelled. */
    static BooleanSupplier stopWhen(CancellationToken t, BooleanSupplier other) {
        return () -> t.isCancelled() || other.getAsBoolean();
    }
}
