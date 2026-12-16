package co.timefiber.corra.services.dbaas;

import co.timefiber.corra.core.internal.SealedSecret;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.extension.ResponseDefinitionTransformerV2;
import com.github.tomakehurst.wiremock.http.ResponseDefinition;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A mock Corra DBaaS credential delivery: seals the password to the recipient_key the request carries, as Corra
 * does (compact JWE, ECDH-ES+A256KW / A256GCM, protected header kid + corra_bind). {@link #mode} makes it misbehave.
 */
public final class SealingTransformer implements ResponseDefinitionTransformerV2 {
    public static final String NAME = "seal-credential";
    public static final String PASSWORD = "Xk9#pL2v-not-a-real-password";
    public static final String BIND = "reveal:databases/6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20/reporting_ro@v3";

    public enum Mode { GOOD, BIND_MISMATCH, OTHER_KEY, BAD_TAG }

    public static volatile Mode mode = Mode.GOOD;
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public ResponseDefinition transform(ServeEvent event) {
        try {
            JsonNode body = JSON.readTree(event.getRequest().getBodyAsString());
            JsonNode jwk = body.path("recipient_key");
            ECPublicKey key = mode == Mode.OTHER_KEY ? SealedSecret.Recipient.generate(null).publicKey()
                    : publicKey(jwk.path("x").asText(), jwk.path("y").asText());
            Map<String, String> header = new LinkedHashMap<>();
            if (jwk.hasNonNull("kid")) {
                header.put("kid", jwk.get("kid").asText());
            }
            header.put("corra_bind", mode == Mode.BIND_MISMATCH ? BIND.replace("@v3", "@v2") : BIND);
            String jwe = SealedSecret.seal(key, PASSWORD.getBytes(StandardCharsets.UTF_8), header);
            if (mode == Mode.BAD_TAG) {
                String[] p = jwe.split("\\.");
                p[4] = (p[4].charAt(0) == 'A' ? "B" : "A") + p[4].substring(1);
                jwe = String.join(".", p);
            }
            String answer = "{\"username\":\"reporting_ro\",\"sealed\":\"" + jwe + "\",\"corra_bind\":\"" + BIND + "\","
                    + "\"credential_version\":3,\"delivered_at\":\"2026-12-16T10:00:00Z\","
                    + "\"audit_event_id\":\"0f0e0d0c-0b0a-4908-8706-050403020100\"}";
            // A plain string body: WireMock's own (shaded) Jackson cannot write this test's JsonNode.
            return new com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder().withStatus(200)
                    .withHeader("Content-Type", "application/json").withHeader("Cache-Control", "no-store").withBody(answer).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static ECPublicKey publicKey(String x, String y) throws Exception {
        AlgorithmParameters ap = AlgorithmParameters.getInstance("EC");
        ap.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec params = ap.getParameterSpec(ECParameterSpec.class);
        Base64.Decoder d = Base64.getUrlDecoder();
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(
                new ECPoint(new BigInteger(1, d.decode(x)), new BigInteger(1, d.decode(y))), params));
    }

    @Override
    public boolean applyGlobally() {
        return false;
    }

    @Override
    public String getName() {
        return NAME;
    }
}
