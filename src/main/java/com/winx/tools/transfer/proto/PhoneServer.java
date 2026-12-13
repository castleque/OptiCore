package com.winx.tools.transfer.proto;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;

/** The phone waits for the computer: the computer then needs no permission in its firewall. */
public final class PhoneServer implements Closeable {

    static final byte[] QUESTION = "OPTICORE?1".getBytes(StandardCharsets.US_ASCII);
    static final byte[] ANSWER = "OPTICORE!1".getBytes(StandardCharsets.US_ASCII);

    private final Hub hub;
    private final ServerSocket server = new ServerSocket();
    private final DatagramSocket finder;
    /** Connections that are not greeted yet. */
    private final Semaphore places = new Semaphore(8);

    public PhoneServer(Hub hub, int port) throws IOException {
        this(hub, null, port);
    }

    /** @param on only this address; null = every network. Port 0 = any free one */
    PhoneServer(Hub hub, InetAddress on, int port) throws IOException {
        this.hub = hub;
        DatagramSocket u = null;
        try {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(on, port));
            u = new DatagramSocket(null);
            u.setReuseAddress(true);
            u.bind(new InetSocketAddress(on, server.getLocalPort()));
        } catch (IOException e) {
            server.close();
            if (u != null) u.close();
            throw e;
        }
        finder = u;
        start("transfer-accept", this::accept);
        start("transfer-answer", this::answer);
    }

    public int port() {
        return server.getLocalPort();
    }

    private static void start(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    /** Takes new connections, only a few at a time: strangers must not use up the memory. */
    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                if (!places.tryAcquire()) {
                    s.close();
                    continue;
                }
                start("transfer-greet", () -> {
                    try {
                        hub.serve(s);
                    } finally {
                        places.release();
                    }
                });
            } catch (IOException e) {
                pause();
            }
        }
    }

    /** Answers the search in the local network: who we are and on which port we listen. */
    private void answer() {
        byte[] me = Crypto.bytes(o -> {
            o.write(ANSWER);
            o.write(Handshake.unhex(hub.id()));
            o.writeShort(server.getLocalPort());
            o.writeUTF(hub.name());
        });
        byte[] b = new byte[64];
        while (!finder.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(b, b.length);
                finder.receive(p);
                if (starts(p, QUESTION)) finder.send(new DatagramPacket(me, me.length, p.getSocketAddress()));
            } catch (IOException e) {
                pause();
            }
        }
    }

    static boolean starts(DatagramPacket p, byte[] with) {
        if (p.getLength() < with.length) return false;
        for (int i = 0; i < with.length; i++) if (p.getData()[p.getOffset() + i] != with[i]) return false;
        return true;
    }

    private static void pause() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        try {
            server.close();
        } catch (IOException e) {
            // closed anyway
        }
        finder.close();
    }
}
