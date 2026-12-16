package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.CorraClientException;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class ClientAssertionSignerTest {
    static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC);

    @ParameterizedTest
    @ValueSource(strings = {"EdDSA", "ES256", "RS256", "PS256"})
    void signsAnAssertionTheKeyVerifies(String alg) throws Exception {
        KeyPair kp = FakeWarehouseMcp.keyPair(alg);
        ClientAssertionSigner s = ClientAssertionSigner.fromPem(FakeWarehouseMcp.pem(kp), "PS256".equals(alg) ? "PS256" : null, FIXED);
        assertEquals(alg, s.algorithm());
        String jwt = s.sign("wid_01EXAMPLE", "https://warehouse-mcp.example.com");
        String[] p = jwt.split("\\.");
        assertEquals(3, p.length);
        JsonNode header = FakeWarehouseMcp.JSON.readTree(Base64.getUrlDecoder().decode(p[0]));
        JsonNode claims = FakeWarehouseMcp.JSON.readTree(Base64.getUrlDecoder().decode(p[1]));
        assertEquals(alg, header.path("alg").asText());
        assertEquals("JWT", header.path("typ").asText());
        assertEquals(2, header.size(), "no kid, jku, jwk or x5u");
        assertEquals("wid_01EXAMPLE", claims.path("iss").asText());
        assertEquals("wid_01EXAMPLE", claims.path("sub").asText());
        assertEquals("https://warehouse-mcp.example.com", claims.path("aud").asText());
        assertEquals(FIXED.instant().getEpochSecond(), claims.path("iat").asLong());
        assertEquals(FIXED.instant().getEpochSecond() + 120, claims.path("exp").asLong());
        assertTrue(claims.path("jti").asText().matches("[0-9a-f]{32}"));
        byte[] sig = Base64.getUrlDecoder().decode(p[2]);
        if ("ES256".equals(alg)) {
            assertEquals(64, sig.length, "JOSE R||S, not DER");
        }
        assertTrue(FakeWarehouseMcp.verify(alg, kp.getPublic(), (p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII), sig));
        assertFalse(FakeWarehouseMcp.verify(alg, FakeWarehouseMcp.keyPair(alg).getPublic(),
                (p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII), sig), "another key does not verify it");
        assertNotEquals(claims.path("jti").asText(), FakeWarehouseMcp.JSON.readTree(Base64.getUrlDecoder()
                .decode(s.sign("wid_01EXAMPLE", "https://warehouse-mcp.example.com").split("\\.")[1])).path("jti").asText());
    }

    @Test
    void ed25519IsAnAliasOfEdDsa() throws Exception {
        String pem = FakeWarehouseMcp.pem(FakeWarehouseMcp.keyPair("EdDSA"));
        assertEquals("EdDSA", ClientAssertionSigner.fromPem(pem, "Ed25519").algorithm());
    }

    @Test
    void refusesAnAlgorithmThatDoesNotFitTheKey() throws Exception {
        String ec = FakeWarehouseMcp.pem(FakeWarehouseMcp.keyPair("ES256"));
        CorraClientException e = assertThrows(CorraClientException.class, () -> ClientAssertionSigner.fromPem(ec, "RS256"));
        assertTrue(e.getMessage().contains("P-256"));
    }

    @Test
    void refusesSmallRsaKeysAndOtherCurves() throws Exception {
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(1024);
        assertThrows(CorraClientException.class, () -> ClientAssertionSigner.fromPem(FakeWarehouseMcp.pem(rsa.generateKeyPair()), null));
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new java.security.spec.ECGenParameterSpec("secp384r1"));
        assertThrows(CorraClientException.class, () -> ClientAssertionSigner.fromPem(FakeWarehouseMcp.pem(ec.generateKeyPair()), null));
    }

    @Test
    void refusesWhatIsNotPkcs8() {
        CorraClientException e = assertThrows(CorraClientException.class,
                () -> ClientAssertionSigner.fromPem("-----BEGIN EC PRIVATE KEY-----\nAAAA\n-----END EC PRIVATE KEY-----\n", null));
        assertTrue(e.getMessage().contains("PKCS#8"));
    }
}
