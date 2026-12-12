package com.winx.tools.transfer.proto;

/** One file on its way, or already there. */
public final class Transfer {

    public enum State { WAITING, RUNNING, DONE, FAILED, CANCELLED }

    /** Why it failed. */
    public enum Problem { NONE, NOT_READ, NOT_SAVED, REFUSED }

    public final boolean incoming;
    public final String path;
    public final long started = System.currentTimeMillis();
    final Source source;
    final int id;

    volatile long size;
    volatile long done;
    volatile State state = State.WAITING;
    volatile Problem problem = Problem.NONE;
    volatile Object result;
    volatile boolean stop;
    volatile long bytesPerSecond;
    long speedTime;
    long speedDone;

    Transfer(int id, Source source) {
        this.id = id;
        this.source = source;
        this.incoming = false;
        this.path = source.path();
        this.size = source.size();
    }

    Transfer(int id, String path, long size) {
        this.id = id;
        this.source = null;
        this.incoming = true;
        this.path = path;
        this.size = size;
    }

    public String name() {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** -1 when unknown. */
    public long size() { return size; }
    public long done() { return done; }
    public State state() { return state; }
    public Problem problem() { return problem; }
    public long bytesPerSecond() { return bytesPerSecond; }
    public boolean active() { return state == State.WAITING || state == State.RUNNING; }

    /** What the receiving side made of the file; null for files we sent. */
    public Object result() { return result; }

    /** @return true when it is time to show it */
    boolean moved(int n) {
        done += n;
        long now = System.nanoTime();
        if (speedTime == 0) {
            speedTime = now;
            speedDone = done;
            return true;
        }
        long passed = now - speedTime;
        if (passed < 250_000_000L) return false;
        long speed = (long) ((done - speedDone) * 1e9 / passed);
        bytesPerSecond = bytesPerSecond == 0 ? speed : (bytesPerSecond + speed) / 2;
        speedTime = now;
        speedDone = done;
        return true;
    }

    void restart() {
        done = 0;
        speedTime = 0;
        bytesPerSecond = 0;
        state = State.WAITING;
    }
}
