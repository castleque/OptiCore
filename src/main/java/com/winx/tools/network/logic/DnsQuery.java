package com.winx.tools.network.logic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

import static com.winx.core.L.tr;

/**
 * One DNS question ("A" record) sent straight to a chosen server over UDP port 53. Windows'
 * own resolver cannot be told which server to ask, so the packet is built here (RFC 1035).
 */
public final class DnsQuery {

    private DnsQuery() {}

    /** Round trip in ms. Throws when there is no answer in time or the server reports a failure. */
    public static double ask(InetAddress server, String name, int timeoutMs) throws IOException {
        return ask(server, 53, name, timeoutMs);
    }

    static double ask(InetAddress server, int port, String name, int timeoutMs) throws IOException {
        int id = ThreadLocalRandom.current().nextInt(1, 0xFFFF);
        byte[] q = build(id, name);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(timeoutMs);
            byte[] buf = new byte[1500];
            long start = System.nanoTime();
            long deadline = start + timeoutMs * 1_000_000L;
            s.send(new DatagramPacket(q, q.length, new InetSocketAddress(server, port)));
            while (true) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                long took = System.nanoTime() - start;
                int code = check(buf, p.getLength(), id);
                if (code >= 0) {
                    // 0 = found, 3 = no such name: both are an answer; 2 = server failure
                    if (code == 0 || code == 3) return took / 1_000_000.0;
                    throw new IOException(tr("DNS-сервер ответил ошибкой {0}", code));
                }
                int left = (int) ((deadline - System.nanoTime()) / 1_000_000);
                if (left <= 0) throw new SocketTimeoutException();
                s.setSoTimeout(left);
            }
        }
    }

    /** Query packet: header with "recursion desired", one question for {@code name} IN A. */
    static byte[] build(int id, String name) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(id >> 8);
        out.write(id);
        out.write(0x01); // RD
        out.write(0x00);
        out.write(0);
        out.write(1); // one question
        for (int i = 0; i < 6; i++) out.write(0);
        for (String label : name.split("\\.")) {
            byte[] b = label.getBytes(StandardCharsets.US_ASCII);
            if (b.length == 0 || b.length > 63) throw new IllegalArgumentException(tr("Неверное имя: {0}", name));
            out.write(b.length);
            out.write(b, 0, b.length);
        }
        out.write(0);
        out.write(0);
        out.write(1); // A
        out.write(0);
        out.write(1); // IN
        return out.toByteArray();
    }

    /** The response code, or -1 when the packet is not the answer to {@code id}. */
    static int check(byte[] b, int len, int id) {
        if (len < 12) return -1;
        int gotId = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
        boolean response = (b[2] & 0x80) != 0;
        if (gotId != id || !response) return -1;
        return b[3] & 0x0F;
    }
}
