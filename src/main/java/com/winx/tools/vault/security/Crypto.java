package com.winx.tools.vault.security;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * AES-GCM with a key made from the password. The key lives only in this object, in memory, while
 * «Сейф» is open; {@link #forget()} wipes it. Each value gets its own random 12-byte IV, stored in
 * front of the encrypted bytes, all in Base64.
 */
public final class Crypto {

    private static final int IV = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private byte[] key;

    public Crypto(char[] password, byte[] keySalt) {
        key = PasswordUtil.pbkdf2(password, keySalt);
    }

    /** Null and "" stay as they are: an empty field has nothing to hide. */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return plain;
        try {
            byte[] iv = new byte[IV];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is part of every Java", e);
        }
    }

    /** @throws WrongKeyException when the value was made with another key or was changed */
    public String decrypt(String stored) {
        if (stored == null || stored.isEmpty()) return stored;
        try {
            byte[] all = Base64.getDecoder().decode(stored);
            if (all.length <= IV) throw new WrongKeyException();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(TAG_BITS, all, 0, IV));
            return new String(c.doFinal(all, IV, all.length - IV), StandardCharsets.UTF_8);
        } catch (AEADBadTagException | IllegalArgumentException e) {
            throw new WrongKeyException();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is part of every Java", e);
        }
    }

    /** Overwrites the key; the object cannot be used after this. */
    public void forget() {
        if (key != null) Arrays.fill(key, (byte) 0);
        key = null;
    }

    public boolean open() {
        return key != null;
    }

    private byte[] key() {
        if (key == null) throw new IllegalStateException("«Сейф» is locked");
        return key;
    }

    /** The value does not open with this key. */
    public static final class WrongKeyException extends RuntimeException {
        WrongKeyException() {
            super("wrong key or damaged value");
        }
    }
}
