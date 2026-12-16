package co.timefiber.corra.core.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.SecretString;
import co.timefiber.corra.core.exception.CorraClientException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SealedSecretTest {
    @Test
    void concatKdfMatchesRfc7518AppendixC() throws Exception {
        int[] zi = {158, 86, 217, 29, 129, 113, 53, 211, 114, 131, 66, 131, 191, 132, 38, 156, 251, 49, 110, 163, 218, 128, 106, 72,
            246, 218, 167, 121, 140, 254, 144, 196};
        byte[] z = new byte[zi.length];
        for (int i = 0; i < zi.length; i++) {
            z[i] = (byte) zi[i];
        }
        byte[] k = SealedSecret.concatKdf(z, "A128GCM", "Alice".getBytes(StandardCharsets.US_ASCII),
                "Bob".getBytes(StandardCharsets.US_ASCII), 128);
        assertEquals("VqqN6vgjbSBcIijNcacQGg", Base64.getUrlEncoder().withoutPadding().encodeToString(k));
    }

    @Test
    void roundTripCarriesTheHeader() {
        SealedSecret.Recipient r = SealedSecret.Recipient.generate("k-1");
        Map<String, String> jwk = r.publicJwk();
        assertEquals("EC", jwk.get("kty"));
        assertEquals("P-256", jwk.get("crv"));
        assertEquals(43, jwk.get("x").length());
        assertEquals(43, jwk.get("y").length());
        assertEquals("k-1", jwk.get("kid"));
        String jwe = SealedSecret.seal(r.publicKey(), "s3cr3t-pw".getBytes(StandardCharsets.UTF_8),
                Map.of("kid", "k-1", "corra_bind", "reveal:x@v1"));
        SealedSecret.Opened o = r.open(jwe);
        assertArrayEquals("s3cr3t-pw".getBytes(StandardCharsets.UTF_8), o.plaintext());
        assertEquals("reveal:x@v1", o.header().path("corra_bind").asText());
        r.discard();
        assertThrows(IllegalStateException.class, () -> r.open(jwe));
    }

    @Test
    void wrongKeyAndTamperingAreRefused() {
        SealedSecret.Recipient r = SealedSecret.Recipient.generate(null);
        String jwe = SealedSecret.seal(r.publicKey(), "pw".getBytes(StandardCharsets.UTF_8), Collections.emptyMap());
        SealedSecret.Recipient other = SealedSecret.Recipient.generate(null);
        CorraClientException wrong = assertThrows(CorraClientException.class, () -> other.open(jwe));
        assertFalse(wrong.getMessage().contains(jwe.split("\\.")[3]), "never echoes the ciphertext");

        String[] p = jwe.split("\\.");
        char c = p[4].charAt(0);
        p[4] = (c == 'A' ? 'B' : 'A') + p[4].substring(1);
        assertThrows(CorraClientException.class, () -> r.open(String.join(".", p)));

        assertThrows(CorraClientException.class, () -> r.open("a.b.c"));
        assertThrows(CorraClientException.class, () -> r.open(null));
    }

    @Test
    void secretStringIsMasked() {
        SecretString s = SecretString.of("hunter2");
        assertEquals("*** secret ***", s.toString());
        assertFalse(String.valueOf(s).contains("hunter2"));
        assertEquals("hunter2", s.value());
        assertTrue(s.equals(SecretString.of("hunter2")));
    }
}
