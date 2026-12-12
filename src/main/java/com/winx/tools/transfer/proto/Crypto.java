package com.winx.tools.transfer.proto;

import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;

/** The standard pieces the connection is made of: ECDH on P-256, HKDF and SHA-256. */
final class Crypto {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Crypto() {}

    static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    static KeyPair newKeys() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
        return g.generateKeyPair();
    }

    /** Common secret of two sides that know only each other's public keys. */
    static byte[] agree(KeyPair mine, byte[] other) throws GeneralSecurityException {
        ECPublicKey key = (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(other));
        check((ECPublicKey) mine.getPublic(), key);
        KeyAgreement a = KeyAgreement.getInstance("ECDH");
        PrivateKey secret = mine.getPrivate();
        a.init(secret);
        a.doPhase(key, true);
        return a.generateSecret();
    }

    /** A key from the network has to be a real point of the same curve. */
    private static void check(ECPublicKey mine, ECPublicKey key) throws GeneralSecurityException {
        if (!mine.getParams().getCurve().equals(key.getParams().getCurve())) throw new GeneralSecurityException("other curve");
        BigInteger p = ((ECFieldFp) mine.getParams().getCurve().getField()).getP();
        BigInteger x = key.getW().getAffineX();
        BigInteger y = key.getW().getAffineY();
        if (x == null || y == null || x.signum() < 0 || y.signum() < 0 || x.compareTo(p) >= 0 || y.compareTo(p) >= 0) throw new GeneralSecurityException("bad point");
        BigInteger right = x.multiply(x).add(mine.getParams().getCurve().getA()).multiply(x).add(mine.getParams().getCurve().getB()).mod(p);
        if (!y.multiply(y).mod(p).equals(right)) throw new GeneralSecurityException("point is not on the curve");
    }

    /** Hash of parts; each goes with its length, so they cannot run into one another. */
    static byte[] hash(byte[]... parts) throws GeneralSecurityException {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        for (byte[] p : parts) {
            d.update(new byte[]{(byte) (p.length >> 24), (byte) (p.length >> 16), (byte) (p.length >> 8), (byte) p.length});
            d.update(p);
        }
        return d.digest();
    }

    /** HKDF (RFC 5869) with SHA-256. */
    static byte[] hkdf(byte[] secret, byte[] salt, String info, int length) throws GeneralSecurityException {
        byte[] prk = hmac(salt, secret);
        byte[] out = new byte[length];
        byte[] t = new byte[0];
        byte[] label = info.getBytes(StandardCharsets.UTF_8);
        for (int at = 0, n = 1; at < length; n++) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(t, 0, t.length);
            b.write(label, 0, label.length);
            b.write(n);
            t = hmac(prk, b.toByteArray());
            int part = Math.min(t.length, length - at);
            System.arraycopy(t, 0, out, at, part);
            at += part;
        }
        return out;
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(data);
    }

    interface Writing {
        void to(DataOutputStream out) throws IOException;
    }

    static byte[] bytes(Writing w) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try {
            w.to(new DataOutputStream(b));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return b.toByteArray();
    }
}
