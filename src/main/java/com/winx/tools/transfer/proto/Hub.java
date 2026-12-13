package com.winx.tools.transfer.proto;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One side of the transfer, the same for the computer and the phone: whom it knows, whom it is
 * connected to now, and the list of files. Files given without a connection wait for it.
 */
public final class Hub implements Closeable {

    /** Port of the phone: TCP for files, UDP to be found. */
    public static final int PORT = 48620;

    private static final int ANSWER = 10_000;
    private static final int PERSON = 120_000;
    private static final int LIST = 200;
    private static final int TEXTS = 20;
    /** Ends the greeting of a side that understands texts. */
    private static final int WITH_TEXTS = 1;

    /** @param shared the person sent exactly this; otherwise it is what they copied */
    record Text(String text, boolean shared) {}

    public enum Said { SENT, WAITS, NOT_CONNECTED, OLD_VERSION, TOO_LONG }

    private record Greeting(String id, String name, boolean texts) {}

    public interface Store {
        List<Device> load();

        void save(List<Device> devices);
    }

    /** Everything comes from network threads. */
    public interface Events {
        /** Connection, devices or files are not what they were. */
        void changed();

        /** A file is completely received. */
        void received(Transfer t);

        /** A text has come. @param shared sent by "Share", otherwise copied */
        default void text(String text, boolean shared) {}

        /**
         * Are these digits the same on both screens?
         *
         * @return null when there is nobody to ask now
         */
        CompletableFuture<Boolean> confirm(String name, String code);

        /** The question about the digits is over. */
        void confirmed(boolean paired);
    }

    private final String id;
    private final String name;
    private final Store store;
    private final Sink sink;
    private final Events events;
    private final List<Device> devices = new ArrayList<>();
    private final List<Transfer> transfers = new ArrayList<>(); // the newest is the first
    private final List<Transfer> pending = new ArrayList<>();
    private final List<Text> unsaid = new ArrayList<>();
    private Link link;
    private boolean pairing;
    private boolean closed;
    private int lastId;

    /** @param id 32 hexadecimal digits: {@link #newId()} once for the installation */
    public Hub(String id, String name, Store store, Sink sink, Events events) {
        this.id = id;
        this.name = clean(name);
        this.store = store;
        this.sink = sink;
        this.events = events;
        this.devices.addAll(store.load());
    }

    public static String newId() {
        return Handshake.hex(Crypto.random(16));
    }

    public String id() { return id; }
    public String name() { return name; }

    public synchronized List<Device> devices() {
        return new ArrayList<>(devices);
    }

    /** Connected device; null when there is none. */
    public synchronized Device peer() {
        return link == null ? null : link.peer;
    }

    public synchronized List<Transfer> transfers() {
        return new ArrayList<>(transfers);
    }

    public synchronized Device device(String deviceId) {
        for (Device d : devices) if (d.id().equals(deviceId)) return d;
        return null;
    }

    /** Forgets the device: its secret is deleted and the connection with it is closed. */
    public void forget(Device d) {
        Link l;
        synchronized (this) {
            devices.removeIf(x -> x.id().equals(d.id()));
            store.save(new ArrayList<>(devices));
            l = link != null && link.peer.id().equals(d.id()) ? link : null;
        }
        if (l != null) l.close();
        events.changed();
    }

    private synchronized void remember(Device d) {
        devices.removeIf(x -> x.id().equals(d.id()));
        devices.add(0, d);
        store.save(new ArrayList<>(devices));
    }

    // ---------- files ----------

    public void send(List<? extends Source> files) {
        List<Transfer> list = new ArrayList<>();
        Link l;
        synchronized (this) {
            for (Source f : files) list.add(new Transfer(++lastId, f));
            for (Transfer t : list) transfers.add(0, t);
            trim();
            l = link;
            if (l == null) pending.addAll(list);
        }
        if (l != null) l.send(list);
        events.changed();
    }

    /** @param wait without a connection the text waits for it, as files do */
    public Said say(String text, boolean shared, boolean wait) {
        if (text.getBytes(StandardCharsets.UTF_8).length > Link.MAX_TEXT) return Said.TOO_LONG;
        Text t = new Text(text, shared);
        synchronized (this) {
            if (link != null && !link.texts) return Said.OLD_VERSION;
            if (link != null && link.say(t)) return Said.SENT;
            if (!wait) return Said.NOT_CONNECTED;
            unsaid.add(t);
            if (unsaid.size() > TEXTS) unsaid.remove(0);
            return Said.WAITS;
        }
    }

    /** Cancels a file, whether it still waits for a connection or is already on its way. */
    public void cancel(Transfer t) {
        Link l;
        boolean waiting;
        synchronized (this) {
            waiting = pending.remove(t);
            l = link;
        }
        if (waiting) t.state = Transfer.State.CANCELLED;
        else if (l != null) l.cancel(t);
        events.changed();
    }

    /** Everything that is over leaves the list; the files stay. */
    public void clear() {
        synchronized (this) {
            transfers.removeIf(t -> !t.active());
        }
        events.changed();
    }

    public synchronized boolean busy() {
        for (Transfer t : transfers) if (t.state == Transfer.State.RUNNING) return true;
        return false;
    }

    private void trim() {
        for (int i = transfers.size() - 1; i >= 0 && transfers.size() > LIST; i--) if (!transfers.get(i).active()) transfers.remove(i);
    }

    // ---------- the computer calls ----------

    /** Meets a new phone. Returns after both people answered. @return false when the digits were not confirmed */
    public boolean pair(String host, int port) throws IOException {
        synchronized (this) {
            if (pairing || closed) return false;
            pairing = true;
        }
        try (Closer c = new Closer(dial(host, port))) {
            c.keep = meet(Handshake.pairClient(c.socket), host);
            return c.keep;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        } finally {
            synchronized (this) {
                pairing = false;
            }
        }
    }

    /** Connects to a phone met before. */
    public void connect(Device d, String host, int port) throws IOException {
        synchronized (this) {
            if (link != null || closed) return;
        }
        try (Closer c = new Closer(dial(host, port))) {
            c.keep = again(Handshake.resumeClient(c.socket, id, d.secret()), d, host);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** Connects to the address and gives up after four seconds. */
    private static Socket dial(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 4000);
            prepare(s);
            return s;
        } catch (IOException | RuntimeException e) {
            s.close();
            throw e;
        }
    }

    private static void prepare(Socket s) throws IOException {
        s.setTcpNoDelay(true);
        s.setSoTimeout(ANSWER);
    }

    // ---------- the phone answers ----------

    /** Takes one incoming connection until it fails or becomes {@link #peer()}. */
    void serve(Socket socket) {
        try (Closer c = new Closer(socket)) {
            prepare(socket);
            DataInputStream in = Channel.input(socket);
            if (in.readInt() != Handshake.MAGIC || in.readByte() != Handshake.VERSION) return;
            int mode = in.readByte();
            if (mode == Handshake.PAIR) c.keep = servePair(socket, in);
            else if (mode == Handshake.RESUME) c.keep = serveAgain(socket, in);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            // somebody else's or a broken connection
        }
    }

    /** Pairing with a new device. Only one at a time, so that two codes are never on the screen. */
    private boolean servePair(Socket s, DataInputStream in) throws IOException, GeneralSecurityException {
        synchronized (this) {
            if (pairing || closed) {
                Handshake.write(s, o -> o.writeByte(Handshake.BUSY));
                return false;
            }
            pairing = true;
        }
        try {
            return meet(Handshake.pairServer(s, in), s.getInetAddress().getHostAddress());
        } finally {
            synchronized (this) {
                pairing = false;
            }
        }
    }

    /** A paired device comes back. A stranger and a second device are told why they are refused. */
    private boolean serveAgain(Socket s, DataInputStream in) throws IOException, GeneralSecurityException {
        byte[] who = Handshake.exactly(in, 16);
        Device d = device(Handshake.hex(who));
        Device now = peer();
        if (d == null || now != null && !now.id().equals(d.id())) {
            Handshake.write(s, o -> o.writeByte(d == null ? Handshake.UNKNOWN : Handshake.BUSY));
            return false;
        }
        return again(Handshake.resumeServer(s, in, who, d.secret()), d, s.getInetAddress().getHostAddress());
    }

    // ---------- both ----------

    private void hello(Channel c) throws IOException {
        c.send(Link.HELLO, Crypto.bytes(o -> {
            o.write(Handshake.unhex(id));
            o.writeUTF(name);
            o.writeByte(WITH_TEXTS);
        }));
    }

    private static Greeting other(Channel c) throws IOException {
        if (c.receive() != Link.HELLO) throw new IOException("no greeting");
        DataInputStream in = c.body();
        return new Greeting(Handshake.hex(Handshake.exactly(in, 16)), clean(in.readUTF()), in.read() >= WITH_TEXTS);
    }

    private boolean meet(Handshake.Result r, String host) throws IOException {
        Channel c = r.channel();
        hello(c);
        Greeting who = other(c);
        CompletableFuture<Boolean> answer = events.confirm(who.name(), r.code());
        if (answer == null) {
            c.send(Link.CONFIRM, new byte[]{0});
            return false;
        }
        boolean ok = false;
        try {
            // the answer comes from the screen's thread, and Android does not let that one use the network
            CompletableFuture<Void> told = answer.thenAcceptAsync(yes -> {
                try {
                    c.send(Link.CONFIRM, new byte[]{(byte) (yes ? 1 : 0)});
                } catch (IOException e) {
                    c.close();
                }
                if (!yes) c.close();
            }, work -> new Thread(work, "transfer-confirm").start());
            c.timeout(PERSON);
            if (c.receive() != Link.CONFIRM || c.length() != 1 || c.buffer()[1] != 1) return false;
            if (!answer.get(PERSON, TimeUnit.MILLISECONDS)) return false;
            told.get(ANSWER, TimeUnit.MILLISECONDS); // nothing may overtake our "yes"
            Device d = new Device(who.id(), who.name(), r.secret(), host);
            remember(d);
            open(c, d, who.texts());
            ok = true;
            return true;
        } catch (IOException e) {
            // whoever says "no" hangs up, and that can be noticed before the word itself arrives
            if (e.getCause() instanceof GeneralSecurityException) throw e;
            return false;
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            return false;
        } finally {
            events.confirmed(ok);
        }
    }

    private boolean again(Handshake.Result r, Device d, String host) throws IOException {
        hello(r.channel());
        Greeting who = other(r.channel());
        if (!who.id().equals(d.id())) throw new IOException("other device");
        Device now = d.at(who.name(), host);
        if (!now.name().equals(d.name()) || !now.address().equals(d.address())) remember(now);
        open(r.channel(), now, who.texts());
        return true;
    }

    /** Makes this connection the current one and passes it the files and texts that waited for it. */
    private void open(Channel c, Device d, boolean texts) throws IOException {
        Link fresh = new Link(c, d, texts, sink, new FromLink());
        Link old;
        List<Transfer> waiting;
        synchronized (this) {
            if (closed) throw new IOException("closed");
            old = link;
            link = fresh;
            waiting = new ArrayList<>(pending);
            pending.clear();
            if (texts) {
                unsaid.forEach(fresh::say);
                unsaid.clear();
            }
        }
        fresh.start();
        if (old != null) old.close();
        if (!waiting.isEmpty()) fresh.send(waiting);
        events.changed();
    }

    private final class FromLink implements Link.Events {

        @Override
        public void started(Transfer t) {
            synchronized (Hub.this) {
                transfers.add(0, t);
                trim();
            }
            events.changed();
        }

        @Override
        public void changed(Transfer t) {
            if (t.incoming && t.state == Transfer.State.DONE) events.received(t);
            events.changed();
        }

        @Override
        public void text(String text, boolean shared) {
            events.text(text, shared);
        }

        @Override
        public void closed(Link l, List<Transfer> unsent) {
            Link now;
            List<Transfer> again = new ArrayList<>();
            synchronized (Hub.this) {
                if (link == l) link = null;
                now = link;
                for (Transfer t : unsent) {
                    if (t.stop) {
                        t.state = Transfer.State.CANCELLED;
                    } else {
                        t.restart(); // goes by itself when the connection is back
                        again.add(t);
                    }
                }
                if (now == null) pending.addAll(0, again);
            }
            if (now != null && !again.isEmpty()) now.send(again);
            events.changed();
        }
    }

    /** Breaks the connection; files that were not sent wait for the next one. */
    public void disconnect() {
        Link l;
        synchronized (this) {
            l = link;
        }
        if (l != null) l.close();
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
        }
        disconnect();
    }

    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < 40; i++) if (!Character.isISOControl(s.charAt(i))) b.append(s.charAt(i));
        String n = b.toString().trim();
        return n.isEmpty() ? "?" : n;
    }

    private static final class Closer implements Closeable {
        final Socket socket;
        boolean keep;

        Closer(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void close() throws IOException {
            if (!keep) socket.close();
        }
    }
}
