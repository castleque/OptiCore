package com.winx.tools.transfer.proto;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;

/**
 * Agreement about keys at the beginning of every connection.
 *
 * <p>The first time (pairing) both sides make new keys and show six digits computed from them. The
 * computer first sends only a hash of its key: somebody in the middle has to choose a key before seeing
 * the other one, so the digits match by chance once in a million. Later connections also mix in the
 * secret kept from the pairing.
 */
final class Handshake {

    static final int MAGIC = 0x4F505443;
    static final int VERSION = 1;
    static final int PAIR = 1;
    static final int RESUME = 2;

    static final int OK = 1;
    static final int UNKNOWN = 2;
    static final int BUSY = 3;

    /** Ready connection; {@code secret} and {@code code} only after pairing. */
    record Result(Channel channel, byte[] secret, String code) {}

    private Handshake() {}

    // ---------- pairing ----------

    static Result pairClient(Socket s) throws IOException, GeneralSecurityException {
        DataInputStream in = Channel.input(s);
        KeyPair keys = Crypto.newKeys();
        byte[] mine = keys.getPublic().getEncoded();
        byte[] nonce = Crypto.random(32);
        byte[] promise = Crypto.hash(mine, nonce);
        write(s, o -> {
            o.writeInt(MAGIC);
            o.writeByte(VERSION);
            o.writeByte(PAIR);
            o.write(promise);
        });
        answer(in);
        byte[] other = block(in);
        byte[] otherNonce = exactly(in, 32);
        write(s, o -> {
            block(o, mine);
            o.write(nonce);
        });
        return paired(s, in, Crypto.agree(keys, other), Crypto.hash(promise, other, otherNonce, mine, nonce), true);
    }

    /** After the magic, the version and the mode. */
    static Result pairServer(Socket s, DataInputStream in) throws IOException, GeneralSecurityException {
        byte[] promise = exactly(in, 32);
        KeyPair keys = Crypto.newKeys();
        byte[] mine = keys.getPublic().getEncoded();
        byte[] nonce = Crypto.random(32);
        write(s, o -> {
            o.writeByte(OK);
            block(o, mine);
            o.write(nonce);
        });
        byte[] other = block(in);
        byte[] otherNonce = exactly(in, 32);
        if (!MessageDigest.isEqual(promise, Crypto.hash(other, otherNonce))) throw new GeneralSecurityException("key was replaced");
        return paired(s, in, Crypto.agree(keys, other), Crypto.hash(promise, mine, nonce, other, otherNonce), false);
    }

    private static Result paired(Socket s, DataInputStream in, byte[] common, byte[] all, boolean client) throws IOException, GeneralSecurityException {
        byte[] k = Crypto.hkdf(common, all, "OptiCore pairing 1", 32 * 3 + 8);
        long n = 0;
        for (int i = 96; i < 104; i++) n = n << 8 | k[i] & 255;
        int code = (int) Long.remainderUnsigned(n, 1_000_000);
        return new Result(channel(s, in, k, client), Arrays.copyOfRange(k, 64, 96), String.format(Locale.ROOT, "%03d %03d", code / 1000, code % 1000));
    }

    // ---------- later connections ----------

    static Result resumeClient(Socket s, String myId, byte[] secret) throws IOException, GeneralSecurityException {
        DataInputStream in = Channel.input(s);
        KeyPair keys = Crypto.newKeys();
        byte[] mine = keys.getPublic().getEncoded();
        byte[] nonce = Crypto.random(32);
        byte[] id = unhex(myId);
        write(s, o -> {
            o.writeInt(MAGIC);
            o.writeByte(VERSION);
            o.writeByte(RESUME);
            o.write(id);
            block(o, mine);
            o.write(nonce);
        });
        answer(in);
        byte[] other = block(in);
        byte[] otherNonce = exactly(in, 32);
        return resumed(s, in, Crypto.agree(keys, other), secret, Crypto.hash(id, mine, nonce, other, otherNonce), true);
    }

    /** After the identifier of the client. */
    static Result resumeServer(Socket s, DataInputStream in, byte[] id, byte[] secret) throws IOException, GeneralSecurityException {
        byte[] other = block(in);
        byte[] otherNonce = exactly(in, 32);
        KeyPair keys = Crypto.newKeys();
        byte[] mine = keys.getPublic().getEncoded();
        byte[] nonce = Crypto.random(32);
        byte[] common = Crypto.agree(keys, other);
        write(s, o -> {
            o.writeByte(OK);
            block(o, mine);
            o.write(nonce);
        });
        return resumed(s, in, common, secret, Crypto.hash(id, other, otherNonce, mine, nonce), false);
    }

    private static Result resumed(Socket s, DataInputStream in, byte[] common, byte[] secret, byte[] all, boolean client) throws IOException, GeneralSecurityException {
        byte[] both = Arrays.copyOf(common, common.length + secret.length);
        System.arraycopy(secret, 0, both, common.length, secret.length);
        return new Result(channel(s, in, Crypto.hkdf(both, all, "OptiCore session 1", 64), client), null, null);
    }

    // ---------- helpers ----------

    private static Channel channel(Socket s, DataInputStream in, byte[] keys, boolean client) throws IOException, GeneralSecurityException {
        byte[] toServer = Arrays.copyOfRange(keys, 0, 32);
        byte[] toClient = Arrays.copyOfRange(keys, 32, 64);
        return new Channel(s, in, client ? toServer : toClient, client ? toClient : toServer);
    }

    private static void answer(DataInputStream in) throws IOException {
        int a = in.readByte();
        if (a == UNKNOWN) throw new RefusedException(false);
        if (a == BUSY) throw new RefusedException(true);
        if (a != OK) throw new IOException("unknown answer " + a);
    }

    static void write(Socket s, Crypto.Writing w) throws IOException {
        s.getOutputStream().write(Crypto.bytes(w));
    }

    private static void block(DataOutputStream o, byte[] b) throws IOException {
        o.writeShort(b.length);
        o.write(b);
    }

    private static byte[] block(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        if (n == 0 || n > 512) throw new IOException("bad length");
        return exactly(in, n);
    }

    static byte[] exactly(DataInputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
}
