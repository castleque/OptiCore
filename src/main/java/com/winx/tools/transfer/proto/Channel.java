package com.winx.tools.transfer.proto;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;

/** Encrypted messages over a socket. A changed, repeated or missing message breaks the connection. */
final class Channel implements Closeable {

    /** Part of a file in one message. */
    static final int CHUNK = 256 * 1024;
    private static final int MAX = CHUNK + 4096;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final SecretKeySpec sendKey;
    private final SecretKeySpec receiveKey;
    private final Cipher sealer;
    private final Cipher opener;
    private long sent;
    private long received;
    private byte[] outBuffer = new byte[4096];
    private byte[] inBuffer = new byte[4096];
    /** The last message: its type, and the content after the first byte. */
    private byte[] plain = new byte[4096];
    private int length;

    Channel(Socket socket, DataInputStream in, byte[] sendKey, byte[] receiveKey) throws IOException, GeneralSecurityException {
        this.socket = socket;
        this.in = in;
        this.out = socket.getOutputStream();
        this.sendKey = new SecretKeySpec(sendKey, "AES");
        this.receiveKey = new SecretKeySpec(receiveKey, "AES");
        this.sealer = Cipher.getInstance("AES/GCM/NoPadding");
        this.opener = Cipher.getInstance("AES/GCM/NoPadding");
    }

    static DataInputStream input(Socket s) throws IOException {
        return new DataInputStream(new BufferedInputStream(s.getInputStream(), 64 * 1024));
    }

    private static GCMParameterSpec nonce(long n) {
        return new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array());
    }

    void send(int type, byte[] body) throws IOException {
        send(type, body, body.length);
    }

    /** Sends one message: its length, then the type and the body, encrypted together. Each has its own number. */
    synchronized void send(int type, byte[] body, int n) throws IOException {
        int size = n + 1 + 16;
        if (outBuffer.length < size + 4) outBuffer = new byte[size + 4];
        ByteBuffer.wrap(outBuffer).putInt(size);
        try {
            sealer.init(Cipher.ENCRYPT_MODE, sendKey, nonce(sent++));
            int at = 4 + sealer.update(new byte[]{(byte) type}, 0, 1, outBuffer, 4);
            at += sealer.doFinal(body, 0, n, outBuffer, at);
            if (at != size + 4) throw new IOException("cipher length " + at);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        out.write(outBuffer, 0, size + 4);
    }

    /** Waits for the next message. @return its type */
    int receive() throws IOException {
        int size = in.readInt();
        if (size < 17 || size > MAX) throw new IOException("bad message");
        if (inBuffer.length < size) inBuffer = new byte[size];
        if (plain.length < size) plain = new byte[size];
        in.readFully(inBuffer, 0, size);
        try {
            opener.init(Cipher.DECRYPT_MODE, receiveKey, nonce(received++));
            length = opener.doFinal(inBuffer, 0, size, plain, 0) - 1;
        } catch (GeneralSecurityException e) {
            throw new IOException("message is not from the paired device", e);
        }
        return plain[0];
    }

    /** Content of the received message: {@link #length()} bytes from position 1. */
    byte[] buffer() {
        return plain;
    }

    int length() {
        return length;
    }

    DataInputStream body() {
        return new DataInputStream(new java.io.ByteArrayInputStream(plain, 1, length));
    }

    void timeout(int ms) throws IOException {
        socket.setSoTimeout(ms);
    }

    String address() {
        return socket.getInetAddress().getHostAddress();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException e) {
            // already closed
        }
    }
}
