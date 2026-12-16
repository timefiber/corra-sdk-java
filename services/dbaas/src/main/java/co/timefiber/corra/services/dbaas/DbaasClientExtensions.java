package co.timefiber.corra.services.dbaas;

import co.timefiber.corra.core.SecretString;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.SealedSecret;
import co.timefiber.corra.services.dbaas.model.CredentialDelivery;
import co.timefiber.corra.services.dbaas.model.DeliverDatabaseUserCredentialRequest;
import co.timefiber.corra.services.dbaas.model.DeliverDatabaseUserCredentialResponse;
import co.timefiber.corra.services.dbaas.model.JsonWebKeyP256;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Hand-written conveniences of {@link DbaasClient}. */
public interface DbaasClientExtensions {
    /**
     * Receives a database user's current password, sealed to a key pair made for this call only
     * ({@code DeliverDatabaseUserCredential}).
     *
     * <p>The SDK generates a fresh P-256 key pair, sends its public key as {@code recipient_key}, opens the compact
     * JWE Corra answers ({@code ECDH-ES+A256KW}, {@code A256GCM}), checks that its protected header's
     * {@code corra_bind} equals the answer's, returns the password as a {@link SecretString} (masked in
     * {@code toString()}) and forgets the private key. No plaintext crosses the wire. Store the password in your own
     * secret store: each credential version is delivered once.
     *
     * <p>When Corra's approval policy asks for approval, the result has {@link DatabaseUserPasswordDelivery#approvalRequired()}
     * true and the approval request's id, and no password: once a person approves it, call this again. A version
     * already delivered or revealed throws {@code SecretAlreadyRetrievedException} (410): rotate the credential to
     * deliver a new one. A person's credentials are refused ({@code 403 permission_denied}).
     *
     * @param request the database, the user name and the {@code purpose} (audited); leave {@code recipientKey}
     *     unset: the SDK makes it
     * @return the password, or the approval the delivery waits for
     * @throws CorraClientException when the sealed answer cannot be opened or its binding does not match
     */
    default DatabaseUserPasswordDelivery deliverDatabaseUserCredentialPassword(DeliverDatabaseUserCredentialRequest request) {
        if (!(this instanceof DbaasClient)) {
            throw new CorraClientException("deliverDatabaseUserCredentialPassword needs a DbaasClient");
        }
        if (request.recipientKey() != null) {
            throw new CorraClientException("deliverDatabaseUserCredentialPassword makes its own recipient key: leave recipientKey unset "
                    + "(or call deliverDatabaseUserCredential to open the JWE yourself).");
        }
        String kid = "corra-sdk-java-" + UUID.randomUUID();
        SealedSecret.Recipient recipient = SealedSecret.Recipient.generate(kid);
        try {
            Map<String, String> jwk = recipient.publicJwk();
            JsonWebKeyP256 key = JsonWebKeyP256.builder().kty(jwk.get("kty")).crv(jwk.get("crv")).x(jwk.get("x")).y(jwk.get("y"))
                    .kid(kid).use("enc").alg(SealedSecret.ALG).build();
            DeliverDatabaseUserCredentialResponse r = ((DbaasClient) this).deliverDatabaseUserCredential(request.toBuilder().recipientKey(key).build());
            if (r.acceptedResponse() != null) {
                return DatabaseUserPasswordDelivery.approval(r.acceptedResponse(), r.responseMetadata());
            }
            CredentialDelivery d = r.credentialDelivery();
            if (d == null || d.sealedValue() == null) {
                throw new CorraClientException("Corra DBaaS DeliverDatabaseUserCredential answered " + r.responseMetadata().statusCode()
                        + " without a sealed credential (request id " + r.responseMetadata().requestId() + ").");
            }
            SealedSecret.Opened opened = recipient.open(d.sealedValue());
            String bind = opened.header().path("corra_bind").asText(null);
            if (bind == null || d.corraBind() == null || !MessageDigest.isEqual(bind.getBytes(StandardCharsets.UTF_8),
                    d.corraBind().getBytes(StandardCharsets.UTF_8))) {
                throw new CorraClientException("The sealed credential's corra_bind does not match the answer's: not trusted "
                        + "(request id " + r.responseMetadata().requestId() + ").");
            }
            String headerKid = opened.header().path("kid").asText(null);
            if (headerKid != null && !headerKid.equals(kid)) {
                throw new CorraClientException("The sealed credential names another key (kid): not trusted (request id "
                        + r.responseMetadata().requestId() + ").");
            }
            byte[] plain = opened.plaintext();
            try {
                return DatabaseUserPasswordDelivery.delivered(d, SecretString.of(new String(plain, StandardCharsets.UTF_8)), r.responseMetadata());
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } finally {
            recipient.discard();
        }
    }

    /**
     * @param request sets up the request (database, user name, purpose)
     * @return the password, or the approval the delivery waits for
     * @see #deliverDatabaseUserCredentialPassword(DeliverDatabaseUserCredentialRequest)
     */
    default DatabaseUserPasswordDelivery deliverDatabaseUserCredentialPassword(Consumer<DeliverDatabaseUserCredentialRequest.Builder> request) {
        return deliverDatabaseUserCredentialPassword(DeliverDatabaseUserCredentialRequest.builder().applyMutation(request).build());
    }
}
