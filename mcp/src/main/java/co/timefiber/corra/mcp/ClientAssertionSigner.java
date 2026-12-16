package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.Json;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.PSSParameterSpec;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Signs {@code private_key_jwt} client assertions (RFC 7523 §2.2) with the workload's private key, using the JDK
 * only.
 *
 * <p>The key is a PKCS#8 PEM ({@code -----BEGIN PRIVATE KEY-----}): Ed25519 (signed {@code EdDSA}), P-256
 * ({@code ES256}, the JOSE R||S signature) or RSA of at least 2048 bits ({@code RS256}, or {@code PS256}). The
 * assertion's header is {@code {"alg", "typ": "JWT"}} (never {@code kid}, {@code jku}, {@code jwk} or {@code x5u});
 * its claims are {@code iss} = {@code sub} = the client ID, {@code aud} = the authorization server's issuer,
 * {@code iat}, {@code exp} = 120 seconds later and a fresh 32-character {@code jti}.
 */
public final class ClientAssertionSigner {
    /** The assertion's lifetime in seconds (the server accepts at most five minutes). */
    public static final long LIFETIME_SECONDS = 120;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PrivateKey key;
    private final String algorithm;
    private final Clock clock;

    private ClientAssertionSigner(PrivateKey key, String algorithm, Clock clock) {
        this.key = key;
        this.algorithm = algorithm;
        this.clock = clock;
    }

    /**
     * @param pem the PKCS#8 PEM private key
     * @param algorithm EdDSA (alias Ed25519), ES256, RS256 or PS256; null to choose from the key
     * @return a signer
     */
    public static ClientAssertionSigner fromPem(String pem, String algorithm) {
        return fromPem(pem, algorithm, Clock.systemUTC());
    }

    /**
     * @param file a PKCS#8 PEM private key file
     * @param algorithm EdDSA (alias Ed25519), ES256, RS256 or PS256; null to choose from the key
     * @return a signer
     */
    public static ClientAssertionSigner fromFile(Path file, String algorithm) {
        try {
            return fromPem(new String(Files.readAllBytes(file), StandardCharsets.US_ASCII), algorithm);
        } catch (IOException e) {
            throw new CorraClientException("Cannot read the Warehouse MCP private key " + file + ": " + e.getMessage(), e);
        }
    }

    static ClientAssertionSigner fromPem(String pem, String algorithm, Clock clock) {
        PrivateKey key = parse(pem);
        String alg = algorithmFor(key, algorithm);
        return new ClientAssertionSigner(key, alg, clock);
    }

    /** @return the {@code alg} the assertions carry: EdDSA, ES256, RS256 or PS256 */
    public String algorithm() {
        return algorithm;
    }

    /**
     * @param clientId the workload's client ID ({@code wid_...})
     * @param audience the authorization server's issuer
     * @return the compact, signed assertion
     */
    public String sign(String clientId, String audience) {
        long now = clock.instant().getEpochSecond();
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", algorithm);
        header.put("typ", "JWT");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", clientId);
        claims.put("sub", clientId);
        claims.put("aud", audience);
        claims.put("iat", now);
        claims.put("exp", now + LIFETIME_SECONDS);
        claims.put("jti", jti());
        String input = b64(json(header)) + "." + b64(json(claims));
        return input + "." + b64(signature(input.getBytes(StandardCharsets.US_ASCII)));
    }

    private byte[] signature(byte[] input) {
        try {
            Signature s;
            switch (algorithm) {
                case "EdDSA":
                    s = Signature.getInstance("Ed25519");
                    break;
                case "ES256":
                    // The JOSE form: R || S, 32 bytes each (never DER).
                    s = Signature.getInstance("SHA256withECDSAinP1363Format");
                    break;
                case "PS256":
                    s = Signature.getInstance("RSASSA-PSS");
                    s.setParameter(new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1));
                    break;
                default:
                    s = Signature.getInstance("SHA256withRSA");
            }
            s.initSign(key);
            s.update(input);
            return s.sign();
        } catch (GeneralSecurityException e) {
            throw new CorraClientException("Cannot sign the client assertion (" + algorithm + "): " + e.getMessage(), e);
        }
    }

    static PrivateKey parse(String pem) {
        if (pem == null || !pem.contains("-----BEGIN PRIVATE KEY-----")) {
            throw new CorraClientException("The Warehouse MCP private key must be a PKCS#8 PEM (-----BEGIN PRIVATE KEY-----): "
                    + "convert it with `openssl pkcs8 -topk8 -nocrypt -in key.pem -out key.p8.pem`.");
        }
        String body = pem.substring(pem.indexOf("-----BEGIN PRIVATE KEY-----") + "-----BEGIN PRIVATE KEY-----".length());
        int end = body.indexOf("-----END PRIVATE KEY-----");
        if (end < 0) {
            throw new CorraClientException("The Warehouse MCP private key PEM has no END line.");
        }
        byte[] der;
        try {
            der = Base64.getMimeDecoder().decode(body.substring(0, end));
        } catch (IllegalArgumentException e) {
            throw new CorraClientException("The Warehouse MCP private key PEM is not base64.", e);
        }
        for (String type : new String[] {"Ed25519", "EC", "RSA"}) {
            try {
                return KeyFactory.getInstance(type).generatePrivate(new PKCS8EncodedKeySpec(der));
            } catch (GeneralSecurityException e) {
                // try the next key type
            }
        }
        throw new CorraClientException("The Warehouse MCP private key is not an Ed25519, P-256 or RSA PKCS#8 key.");
    }

    static String algorithmFor(PrivateKey key, String requested) {
        String alg = requested == null || requested.trim().isEmpty() ? null : requested.trim();
        if (alg != null && alg.equalsIgnoreCase("Ed25519")) {
            alg = "EdDSA";
        }
        if (alg != null && !alg.equals("EdDSA")) {
            alg = alg.toUpperCase(Locale.ROOT);
        }
        String kind;
        String fallback;
        if (key instanceof ECPrivateKey) {
            int bits = ((ECPrivateKey) key).getParams().getOrder().bitLength();
            if (bits != 256) {
                throw new CorraClientException("The Warehouse MCP accepts EC keys on P-256 only (this key has a " + bits + "-bit curve).");
            }
            kind = "P-256";
            fallback = "ES256";
        } else if (key instanceof RSAPrivateKey) {
            int bits = ((RSAPrivateKey) key).getModulus().bitLength();
            if (bits < 2048) {
                throw new CorraClientException("The Warehouse MCP needs an RSA key of at least 2048 bits (this one has " + bits + ").");
            }
            kind = "RSA";
            fallback = "RS256";
        } else {
            kind = "Ed25519";
            fallback = "EdDSA";
        }
        if (alg == null) {
            return fallback;
        }
        boolean ok = ("Ed25519".equals(kind) && alg.equals("EdDSA")) || ("P-256".equals(kind) && alg.equals("ES256"))
                || ("RSA".equals(kind) && (alg.equals("RS256") || alg.equals("PS256")));
        if (!ok) {
            throw new CorraClientException("Signing algorithm " + alg + " does not fit a " + kind + " key: use "
                    + ("RSA".equals(kind) ? "RS256 or PS256" : fallback) + ".");
        }
        return alg;
    }

    private static String jti() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        StringBuilder s = new StringBuilder(32);
        for (byte x : b) {
            s.append(String.format("%02x", x));
        }
        return s.toString();
    }

    private static byte[] json(Map<String, Object> value) {
        try {
            return Json.mapper().writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public String toString() {
        return "ClientAssertionSigner(" + algorithm + ")";
    }
}
