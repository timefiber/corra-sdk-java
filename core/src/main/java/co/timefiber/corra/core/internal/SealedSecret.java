package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraClientException;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Compact JWE with {@code alg} {@code ECDH-ES+A256KW} and {@code enc} {@code A256GCM} on P-256 (RFC 7516,
 * RFC 7518 §4.6 with the Concat KDF, §4.4 AES key wrap, §5.3 AES GCM), with the JDK only. Corra seals delivered
 * secrets this way. Not a public API.
 */
public final class SealedSecret {
    /** The key-management algorithm. */
    public static final String ALG = "ECDH-ES+A256KW";
    /** The content-encryption algorithm. */
    public static final String ENC = "A256GCM";

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder D64 = Base64.getUrlDecoder();
    private static final SecureRandom RANDOM = new SecureRandom();
    // P-256 (secp256r1) curve: y^2 = x^3 - 3x + b (mod p)
    private static final BigInteger P = new BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16);
    private static final BigInteger B = new BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16);

    private SealedSecret() {
    }

    /** A fresh P-256 key pair to receive one sealed secret; drop it after {@link #open(String)}. */
    public static final class Recipient {
        private KeyPair pair;
        private final String kid;

        private Recipient(KeyPair pair, String kid) {
            this.pair = pair;
            this.kid = kid;
        }

        /**
         * @param kid the key id to send ({@code kid}), or null
         * @return a recipient with a new key pair
         */
        public static Recipient generate(String kid) {
            try {
                KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
                g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
                return new Recipient(g.generateKeyPair(), kid);
            } catch (GeneralSecurityException e) {
                throw new CorraClientException("This Java runtime cannot make a P-256 key pair: " + e.getMessage(), e);
            }
        }

        /** @return the key id, or null */
        public String kid() {
            return kid;
        }

        /** @return the public key */
        public ECPublicKey publicKey() {
            return (ECPublicKey) live().getPublic();
        }

        /** @return the public key as a JWK's members: kty, crv, x, y (and kid, use, alg) */
        public Map<String, String> publicJwk() {
            ECPublicKey k = publicKey();
            Map<String, String> m = new LinkedHashMap<>();
            m.put("kty", "EC");
            m.put("crv", "P-256");
            m.put("x", B64.encodeToString(fixed(k.getW().getAffineX())));
            m.put("y", B64.encodeToString(fixed(k.getW().getAffineY())));
            if (kid != null) {
                m.put("kid", kid);
            }
            m.put("use", "enc");
            m.put("alg", ALG);
            return m;
        }

        /**
         * Opens a compact JWE sealed to this key.
         *
         * @param compact the JWE
         * @return the protected header and the plaintext
         * @throws CorraClientException when it is not a JWE for this key, or it was changed
         */
        public Opened open(String compact) {
            return SealedSecret.open(live().getPrivate(), compact);
        }

        /** Forgets the private key (the JDK cannot wipe it; it becomes unreachable). */
        public void discard() {
            pair = null;
        }

        private KeyPair live() {
            if (pair == null) {
                throw new IllegalStateException("The key pair was discarded.");
            }
            return pair;
        }
    }

    /** A JWE's protected header and its plaintext. */
    public static final class Opened {
        private final JsonNode header;
        private final byte[] plaintext;

        Opened(JsonNode header, byte[] plaintext) {
            this.header = header;
            this.plaintext = plaintext;
        }

        /** @return the protected header */
        public JsonNode header() {
            return header;
        }

        /** @return the plaintext (a copy) */
        public byte[] plaintext() {
            return plaintext.clone();
        }
    }

    static Opened open(PrivateKey key, String compact) {
        if (compact == null) {
            throw fail("no JWE");
        }
        String[] parts = compact.trim().split("\\.", -1);
        if (parts.length != 5) {
            throw fail("not a compact JWE (" + parts.length + " parts)");
        }
        JsonNode header;
        try {
            header = Json.mapper().readTree(D64.decode(parts[0]));
        } catch (Exception e) {
            throw fail("the protected header is not JSON");
        }
        if (!ALG.equals(header.path("alg").asText()) || !ENC.equals(header.path("enc").asText())) {
            throw fail("expected alg " + ALG + " and enc " + ENC + ", got " + header.path("alg").asText() + " / " + header.path("enc").asText());
        }
        if (header.has("zip")) {
            throw fail("compressed JWEs are not accepted");
        }
        try {
            JsonNode epk = header.path("epk");
            if (!"EC".equals(epk.path("kty").asText()) || !"P-256".equals(epk.path("crv").asText())) {
                throw fail("the ephemeral key is not a P-256 key");
            }
            PublicKey ephemeral = publicKey(D64.decode(epk.path("x").asText()), D64.decode(epk.path("y").asText()));
            byte[] z = agree(key, ephemeral);
            byte[] kek = concatKdf(z, ALG, decodeOrEmpty(header, "apu"), decodeOrEmpty(header, "apv"), 256);
            Arrays.fill(z, (byte) 0);
            Cipher unwrap = Cipher.getInstance("AESWrap");
            unwrap.init(Cipher.UNWRAP_MODE, new SecretKeySpec(kek, "AES"));
            Arrays.fill(kek, (byte) 0);
            SecretKey cek = (SecretKey) unwrap.unwrap(D64.decode(parts[1]), "AES", Cipher.SECRET_KEY);
            byte[] iv = D64.decode(parts[2]);
            byte[] ct = D64.decode(parts[3]);
            byte[] tag = D64.decode(parts[4]);
            if (iv.length != 12 || tag.length != 16) {
                throw fail("bad IV or tag length");
            }
            Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
            gcm.init(Cipher.DECRYPT_MODE, cek, new GCMParameterSpec(128, iv));
            gcm.updateAAD(parts[0].getBytes(StandardCharsets.US_ASCII));
            byte[] in = new byte[ct.length + tag.length];
            System.arraycopy(ct, 0, in, 0, ct.length);
            System.arraycopy(tag, 0, in, ct.length, tag.length);
            return new Opened(header, gcm.doFinal(in));
        } catch (CorraClientException e) {
            throw e;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Never include key material or the ciphertext: only that it could not be opened.
            throw fail("it cannot be opened with this key, or it was changed (" + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * Seals a plaintext to a P-256 public key (what Corra does; for tests and interoperability checks).
     *
     * @param recipient the recipient's public key
     * @param plaintext the secret
     * @param extraHeader more protected header members (for example kid, corra_bind)
     * @return the compact JWE
     */
    public static String seal(ECPublicKey recipient, byte[] plaintext, Map<String, String> extraHeader) {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            KeyPair eph = g.generateKeyPair();
            ECPublicKey ep = (ECPublicKey) eph.getPublic();
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("alg", ALG);
            h.put("enc", ENC);
            Map<String, String> epk = new LinkedHashMap<>();
            epk.put("kty", "EC");
            epk.put("crv", "P-256");
            epk.put("x", B64.encodeToString(fixed(ep.getW().getAffineX())));
            epk.put("y", B64.encodeToString(fixed(ep.getW().getAffineY())));
            h.put("epk", epk);
            if (extraHeader != null) {
                h.putAll(extraHeader);
            }
            String hdr = B64.encodeToString(Json.mapper().writeValueAsBytes(h));
            byte[] z = agree(eph.getPrivate(), recipient);
            byte[] kek = concatKdf(z, ALG, new byte[0], new byte[0], 256);
            byte[] cekBytes = new byte[32];
            RANDOM.nextBytes(cekBytes);
            SecretKey cek = new SecretKeySpec(cekBytes, "AES");
            Cipher wrap = Cipher.getInstance("AESWrap");
            wrap.init(Cipher.WRAP_MODE, new SecretKeySpec(kek, "AES"));
            byte[] wrapped = wrap.wrap(cek);
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
            gcm.init(Cipher.ENCRYPT_MODE, cek, new GCMParameterSpec(128, iv));
            gcm.updateAAD(hdr.getBytes(StandardCharsets.US_ASCII));
            byte[] out = gcm.doFinal(plaintext);
            byte[] ct = Arrays.copyOfRange(out, 0, out.length - 16);
            byte[] tag = Arrays.copyOfRange(out, out.length - 16, out.length);
            return hdr + "." + B64.encodeToString(wrapped) + "." + B64.encodeToString(iv) + "." + B64.encodeToString(ct) + "."
                    + B64.encodeToString(tag);
        } catch (Exception e) {
            throw new CorraClientException("Cannot seal: " + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * The Concat KDF of RFC 7518 §4.6.2 (NIST SP 800-56A, SHA-256).
     *
     * @param z the shared secret
     * @param algorithmId the {@code alg} (for key agreement with key wrapping) or {@code enc}
     * @param apu PartyUInfo (decoded)
     * @param apv PartyVInfo (decoded)
     * @param keyBits the key length in bits
     * @return the derived key
     * @throws GeneralSecurityException without SHA-256
     */
    static byte[] concatKdf(byte[] z, String algorithmId, byte[] apu, byte[] apv, int keyBits) throws GeneralSecurityException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] alg = algorithmId.getBytes(StandardCharsets.US_ASCII);
        int keyBytes = keyBits / 8;
        byte[] out = new byte[keyBytes];
        int done = 0;
        for (int counter = 1; done < keyBytes; counter++) {
            sha.reset();
            sha.update(ByteBuffer.allocate(4).putInt(counter).array());
            sha.update(z);
            sha.update(ByteBuffer.allocate(4).putInt(alg.length).array());
            sha.update(alg);
            sha.update(ByteBuffer.allocate(4).putInt(apu.length).array());
            sha.update(apu);
            sha.update(ByteBuffer.allocate(4).putInt(apv.length).array());
            sha.update(apv);
            sha.update(ByteBuffer.allocate(4).putInt(keyBits).array());
            byte[] d = sha.digest();
            int n = Math.min(d.length, keyBytes - done);
            System.arraycopy(d, 0, out, done, n);
            done += n;
        }
        return out;
    }

    private static byte[] agree(PrivateKey priv, PublicKey pub) throws GeneralSecurityException {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(pub, true);
        return ka.generateSecret();
    }

    private static PublicKey publicKey(byte[] x, byte[] y) throws GeneralSecurityException {
        if (x.length != 32 || y.length != 32) {
            throw fail("the ephemeral key's coordinates are not 32 bytes");
        }
        BigInteger bx = new BigInteger(1, x);
        BigInteger by = new BigInteger(1, y);
        // Refuse a point that is not on P-256 (an invalid-curve attack would leak the private key).
        if (bx.compareTo(P) >= 0 || by.compareTo(P) >= 0
                || !by.modPow(BigInteger.TWO, P).equals(bx.pow(3).subtract(bx.multiply(BigInteger.valueOf(3))).add(B).mod(P))) {
            throw fail("the ephemeral key is not on P-256");
        }
        java.security.AlgorithmParameters ap = java.security.AlgorithmParameters.getInstance("EC");
        ap.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec params = ap.getParameterSpec(ECParameterSpec.class);
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(bx, by), params));
    }

    private static byte[] decodeOrEmpty(JsonNode header, String name) {
        return header.hasNonNull(name) ? D64.decode(header.get(name).asText()) : new byte[0];
    }

    private static byte[] fixed(BigInteger v) {
        byte[] b = v.toByteArray();
        if (b.length == 32) {
            return b;
        }
        byte[] out = new byte[32];
        if (b.length > 32) {
            System.arraycopy(b, b.length - 32, out, 0, 32);
        } else {
            System.arraycopy(b, 0, out, 32 - b.length, b.length);
        }
        return out;
    }

    private static CorraClientException fail(String why) {
        return new CorraClientException("The sealed secret cannot be opened: " + why + ".");
    }
}
