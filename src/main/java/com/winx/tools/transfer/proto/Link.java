package com.winx.tools.transfer.proto;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Files over an open connection, in both directions at once. One thread only writes to the network and
 * one only reads: a reader that had to write could wait for the other reader forever.
 */
final class Link implements Closeable {

    static final int HELLO = 1;
    static final int CONFIRM = 2;
    private static final int BEGIN = 3;
    private static final int DATA = 4;
    private static final int END = 5;
    private static final int SAVED = 6;
    private static final int ABORT = 7;
    private static final int PING = 8;
    private static final int TEXT = 9;

    /** The longest text in bytes: one message. */
    static final int MAX_TEXT = Channel.CHUNK;

    private static final int PING_EVERY = 4000;
    private static final int SILENCE = 20_000;

    interface Events {
        void started(Transfer incoming);

        void changed(Transfer t);

        void text(String text, boolean shared);

        /** @param unsent files the other side has not confirmed */
        void closed(Link link, List<Transfer> unsent);
    }

    private record Message(int type, byte[] body) {}

    final Device peer;
    /** The other side understands texts; version 11.3 and older would hang up. */
    final boolean texts;
    private final Channel channel;
    private final Sink sink;
    private final Events events;

    private final Object lock = new Object();
    private final Deque<Message> answers = new ArrayDeque<>();
    private final Deque<Transfer> files = new ArrayDeque<>();
    /** Sent or being sent, waiting for "saved". */
    private final Map<Integer, Transfer> unconfirmed = new LinkedHashMap<>();
    private boolean closed;

    // the incoming file: only the reading thread touches these
    private Transfer current;
    private Sink.Target target;

    Link(Channel channel, Device peer, boolean texts, Sink sink, Events events) {
        this.channel = channel;
        this.peer = peer;
        this.texts = texts;
        this.sink = sink;
        this.events = events;
    }

    void start() throws IOException {
        channel.timeout(SILENCE);
        run("transfer-read", this::read);
        run("transfer-write", this::write);
    }

    private interface Work {
        void run() throws IOException, InterruptedException;
    }

    private void run(String name, Work w) {
        Thread t = new Thread(() -> {
            try {
                w.run();
            } catch (IOException | RuntimeException e) {
                // the connection is over: close() tells about it
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                close();
            }
        }, name);
        t.setDaemon(true);
        t.start();
    }

    /** Adds files to the queue. If the connection has just closed, they go back to wait for the next one. */
    void send(List<Transfer> list) {
        synchronized (lock) {
            if (!closed) {
                files.addAll(list);
                lock.notifyAll();
                return;
            }
        }
        events.closed(this, new ArrayList<>(list));
    }

    /** Overtakes the files: goes between their parts. @return false when the connection is over */
    boolean say(Hub.Text t) {
        byte[] b = t.text().getBytes(StandardCharsets.UTF_8);
        synchronized (lock) {
            if (closed) return false;
            answers.add(new Message(TEXT, Crypto.bytes(o -> {
                o.writeByte(t.shared() ? 1 : 0);
                o.write(b);
            })));
            lock.notifyAll();
            return true;
        }
    }

    void cancel(Transfer t) {
        boolean waiting;
        synchronized (lock) {
            t.stop = true;
            waiting = files.remove(t);
        }
        if (waiting) end(t, Transfer.State.CANCELLED, Transfer.Problem.NONE);
    }

    private void end(Transfer t, Transfer.State s, Transfer.Problem p) {
        t.problem = p;
        t.state = s;
        events.changed(t);
    }

    private void answer(int id, Transfer.Problem p) {
        synchronized (lock) {
            answers.add(new Message(SAVED, Crypto.bytes(o -> {
                o.writeInt(id);
                o.writeByte(p.ordinal());
            })));
            lock.notifyAll();
        }
    }

    // ---------- writing ----------

    private void write() throws IOException, InterruptedException {
        while (true) {
            Transfer t;
            synchronized (lock) {
                if (answers.isEmpty() && files.isEmpty() && !closed) lock.wait(PING_EVERY);
                if (closed) return;
                t = answers.isEmpty() ? files.poll() : null;
                if (t != null) unconfirmed.put(t.id, t);
            }
            if (t != null) send(t);
            else if (!answers()) channel.send(PING, new byte[0]);
        }
    }

    /** @return false when there was nothing to answer */
    private boolean answers() throws IOException {
        boolean any = false;
        while (true) {
            Message m;
            synchronized (lock) {
                m = answers.poll();
            }
            if (m == null) return any;
            channel.send(m.type(), m.body());
            any = true;
        }
    }

    private void send(Transfer t) throws IOException {
        InputStream opened;
        try {
            opened = t.source.open();
            if (opened == null) throw new IOException("no file");
        } catch (IOException | RuntimeException e) {
            forget(t);
            end(t, Transfer.State.FAILED, Transfer.Problem.NOT_READ);
            return;
        }
        try (InputStream file = opened) {
            t.state = Transfer.State.RUNNING;
            events.changed(t);
            channel.send(BEGIN, Crypto.bytes(o -> {
                o.writeInt(t.id);
                o.writeUTF(t.path);
                o.writeLong(t.size);
                o.writeLong(t.source.modified());
            }));
            byte[] b = new byte[Channel.CHUNK];
            int n;
            do {
                answers();
                if (t.state != Transfer.State.RUNNING) { // refused by the other side
                    number(ABORT, t);
                    return;
                }
                if (t.stop) {
                    number(ABORT, t);
                    forget(t);
                    end(t, Transfer.State.CANCELLED, Transfer.Problem.NONE);
                    return;
                }
                try {
                    n = fill(file, b);
                } catch (IOException | RuntimeException e) {
                    number(ABORT, t);
                    forget(t);
                    end(t, Transfer.State.FAILED, Transfer.Problem.NOT_READ);
                    return;
                }
                if (n > 0) {
                    channel.send(DATA, b, n);
                    if (t.moved(n)) events.changed(t);
                }
            } while (n == b.length);
            number(END, t);
        }
    }

    private static int fill(InputStream in, byte[] b) throws IOException {
        int at = 0;
        while (at < b.length) {
            int n = in.read(b, at, b.length - at);
            if (n < 0) break;
            at += n;
        }
        return at;
    }

    private void number(int type, Transfer t) throws IOException {
        channel.send(type, Crypto.bytes(o -> o.writeInt(t.id)));
    }

    private void forget(Transfer t) {
        synchronized (lock) {
            unconfirmed.remove(t.id);
        }
    }

    // ---------- reading ----------

    private void read() throws IOException {
        try {
            while (true) message(channel.receive());
        } finally {
            close();
            if (current != null) {
                drop();
                if (current.active()) end(current, Transfer.State.FAILED, Transfer.Problem.NONE);
            }
        }
    }

    /** Handles one message of the other side. The sender is paired, but its data is still checked. */
    private void message(int type) throws IOException {
        if (type == PING) return;
        if (type == DATA) {
            data();
            return;
        }
        if (type == TEXT) {
            if (channel.length() > 1) events.text(new String(channel.buffer(), 2, channel.length() - 1, StandardCharsets.UTF_8), channel.buffer()[1] == 1);
            return;
        }
        DataInputStream in = channel.body();
        int id = in.readInt();
        switch (type) {
            case BEGIN:
                begin(id, in.readUTF(), in.readLong(), in.readLong());
                break;
            case END:
                finish(id);
                break;
            case ABORT:
                if (current == null || current.id != id) break;
                drop();
                if (current.active()) end(current, Transfer.State.CANCELLED, Transfer.Problem.NONE);
                current = null;
                break;
            case SAVED:
                saved(id, in.readByte());
                break;
            default:
                throw new IOException("unknown message " + type);
        }
    }

    /** A file begins. Its name is made safe before anything is created on the disk. */
    private void begin(int id, String path, long size, long modified) throws IOException {
        if (current != null) throw new IOException("file inside a file");
        current = new Transfer(id, SafeName.path(path), size);
        current.state = Transfer.State.RUNNING;
        events.started(current);
        try {
            target = sink.create(current.path, size, modified);
        } catch (IOException | RuntimeException e) {
            refuse(Transfer.State.FAILED, Transfer.Problem.NOT_SAVED);
        }
    }

    private void data() {
        if (target == null) return; // the rest of a refused file
        if (current.stop) {
            refuse(Transfer.State.CANCELLED, Transfer.Problem.REFUSED);
            return;
        }
        try {
            target.out().write(channel.buffer(), 1, channel.length());
        } catch (IOException | RuntimeException e) {
            refuse(Transfer.State.FAILED, Transfer.Problem.NOT_SAVED);
            return;
        }
        if (current.moved(channel.length())) events.changed(current);
    }

    /** A file has ended. It counts as received only when its size is right and it is saved. */
    private void finish(int id) {
        Transfer t = current;
        if (t == null || t.id != id) return;
        if (target != null) {
            try {
                if (t.size >= 0 && t.done != t.size) throw new IOException("size");
                t.result = target.finish();
                target = null;
                t.size = t.done;
                answer(id, Transfer.Problem.NONE);
                end(t, Transfer.State.DONE, Transfer.Problem.NONE);
            } catch (IOException | RuntimeException e) {
                refuse(Transfer.State.FAILED, Transfer.Problem.NOT_SAVED);
            }
        }
        current = null;
    }

    /** The current file is not wanted: what still comes of it is thrown away. */
    private void refuse(Transfer.State s, Transfer.Problem p) {
        drop();
        answer(current.id, p);
        end(current, s, s == Transfer.State.CANCELLED ? Transfer.Problem.NONE : p);
    }

    private void drop() {
        Sink.Target x = target;
        target = null;
        if (x != null) x.abort();
    }

    /** The other side has answered about a file: only now it counts as sent. */
    private void saved(int id, int problem) {
        Transfer t;
        synchronized (lock) {
            t = unconfirmed.remove(id);
        }
        if (t == null) return;
        if (problem == 0) {
            t.size = t.done;
            end(t, Transfer.State.DONE, Transfer.Problem.NONE);
        } else {
            end(t, Transfer.State.FAILED, problem == Transfer.Problem.REFUSED.ordinal() ? Transfer.Problem.REFUSED : Transfer.Problem.NOT_SAVED);
        }
    }

    /** Closes the connection once. Files that were not confirmed go back to be sent again. */
    @Override
    public void close() {
        List<Transfer> unsent = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            closed = true;
            unsent.addAll(unconfirmed.values());
            unsent.addAll(files);
            unconfirmed.clear();
            files.clear();
            lock.notifyAll();
        }
        channel.close();
        events.closed(this, unsent);
    }
}
