package co.timefiber.corra.core.internal;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256 helpers. */
public final class Checksums {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Checksums() {
    }

    /** @return a new SHA-256 digest */
    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * @param bytes bytes
     * @return their SHA-256, lower-case hex
     */
    public static String sha256Hex(byte[] bytes) {
        return hex(sha256().digest(bytes));
    }

    /**
     * @param bytes bytes
     * @param off offset
     * @param len length
     * @return their SHA-256, lower-case hex
     */
    public static String sha256Hex(byte[] bytes, int off, int len) {
        MessageDigest d = sha256();
        d.update(bytes, off, len);
        return hex(d.digest());
    }

    /**
     * @param digest bytes
     * @return lower-case hex
     */
    public static String hex(byte[] digest) {
        char[] out = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            out[i * 2] = HEX[(digest[i] >> 4) & 0xF];
            out[i * 2 + 1] = HEX[digest[i] & 0xF];
        }
        return new String(out);
    }
}
