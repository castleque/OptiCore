package com.winx.tools.transfer.proto;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The computer asks the local network every few seconds which phones are here. */
public final class Finder implements Closeable {

    /** A phone that answered. */
    public record Found(String id, String name, String address, int port) {}

    private final DatagramSocket socket = new DatagramSocket();
    private final int port;
    private final int every;
    private final Supplier<Collection<String>> known;
    private final Consumer<Found> found;

    /** @param known addresses to ask directly: some networks do not deliver questions to everybody */
    public Finder(int port, int everyMs, Supplier<Collection<String>> known, Consumer<Found> found) throws IOException {
        this.port = port;
        this.every = everyMs;
        this.known = known;
        this.found = found;
        socket.setBroadcast(true);
        socket.setSoTimeout(500);
        Thread t = new Thread(this::run, "transfer-find");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        long asked = 0;
        byte[] b = new byte[512];
        while (!socket.isClosed()) {
            try {
                if (asked == 0 || System.nanoTime() - asked > every * 1_000_000L) {
                    asked = System.nanoTime();
                    ask();
                }
                DatagramPacket p = new DatagramPacket(b, b.length);
                socket.receive(p);
                if (!PhoneServer.starts(p, PhoneServer.ANSWER)) continue;
                int skip = PhoneServer.ANSWER.length;
                DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(b, skip, p.getLength() - skip));
                String id = Handshake.hex(Handshake.exactly(in, 16));
                int tcp = in.readUnsignedShort();
                found.accept(new Found(id, Hub.clean(in.readUTF()), p.getAddress().getHostAddress(), tcp));
            } catch (SocketTimeoutException e) {
                // nobody answered in this half of a second
            } catch (IOException | RuntimeException e) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException x) {
                    return;
                }
            }
        }
    }

    private void ask() {
        Set<InetAddress> to = new LinkedHashSet<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getBroadcast() != null) to.add(a.getBroadcast());
            }
        } catch (IOException e) {
            // the network is being changed
        }
        for (String k : known.get()) {
            try {
                to.add(InetAddress.getByName(k));
            } catch (IOException e) {
                // not an address
            }
        }
        for (InetAddress a : to) {
            try {
                socket.send(new DatagramPacket(PhoneServer.QUESTION, PhoneServer.QUESTION.length, a, port));
            } catch (IOException e) {
                // this network does not work now
            }
        }
    }

    @Override
    public void close() {
        socket.close();
    }
}
