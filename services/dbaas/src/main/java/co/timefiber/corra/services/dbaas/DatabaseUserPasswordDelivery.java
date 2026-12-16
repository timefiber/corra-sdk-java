package co.timefiber.corra.services.dbaas;

import co.timefiber.corra.core.ResponseMetadata;
import co.timefiber.corra.core.SecretString;
import co.timefiber.corra.services.dbaas.model.AcceptedResponse;
import co.timefiber.corra.services.dbaas.model.ApprovalRequest;
import co.timefiber.corra.services.dbaas.model.CredentialDelivery;
import java.time.Instant;

/**
 * The result of {@link DbaasClientExtensions#deliverDatabaseUserCredentialPassword}: the opened password, or (when
 * Corra's approval policy applies) the approval request the delivery waits for. {@link #toString()} never shows the
 * password.
 */
public final class DatabaseUserPasswordDelivery {
    private final CredentialDelivery delivery;
    private final SecretString password;
    private final AcceptedResponse accepted;
    private final ResponseMetadata metadata;

    private DatabaseUserPasswordDelivery(CredentialDelivery delivery, SecretString password, AcceptedResponse accepted, ResponseMetadata metadata) {
        this.delivery = delivery;
        this.password = password;
        this.accepted = accepted;
        this.metadata = metadata;
    }

    static DatabaseUserPasswordDelivery delivered(CredentialDelivery d, SecretString password, ResponseMetadata m) {
        // Keep the metadata, not the sealed JWE.
        return new DatabaseUserPasswordDelivery(d.toBuilder().sealedValue(null).build(), password, null, m);
    }

    static DatabaseUserPasswordDelivery approval(AcceptedResponse a, ResponseMetadata m) {
        return new DatabaseUserPasswordDelivery(null, null, a, m);
    }

    /** @return true when the delivery waits for an approval (HTTP 202): no password yet */
    public boolean approvalRequired() {
        return accepted != null;
    }

    /** @return the approval request's id when {@link #approvalRequired()}, else null */
    public String approvalRequestId() {
        return accepted == null || accepted.approvalRequest() == null ? null : accepted.approvalRequest().id();
    }

    /** @return the approval request when {@link #approvalRequired()}, else null */
    public ApprovalRequest approvalRequest() {
        return accepted == null ? null : accepted.approvalRequest();
    }

    /** @return the password (masked in {@code toString()}), or null when {@link #approvalRequired()} */
    public SecretString password() {
        return password;
    }

    /** @return the database user's name, or null when {@link #approvalRequired()} */
    public String username() {
        return delivery == null ? null : delivery.username();
    }

    /** @return the credential version delivered, or null */
    public Integer credentialVersion() {
        return delivery == null ? null : delivery.credentialVersion();
    }

    /** @return the end of the previous password's grace period when a rotation runs, or null */
    public Instant previousValidUntil() {
        return delivery == null ? null : delivery.previousValidUntil();
    }

    /** @return when Corra delivered it, or null */
    public Instant deliveredAt() {
        return delivery == null ? null : delivery.deliveredAt();
    }

    /** @return the audit event's id, or null */
    public String auditEventId() {
        return delivery == null ? null : delivery.auditEventId();
    }

    /** @return the binding the SDK checked ({@code reveal:<credential path>@v<version>}), or null */
    public String corraBind() {
        return delivery == null ? null : delivery.corraBind();
    }

    /** @return the exchange's request id, status and headers */
    public ResponseMetadata responseMetadata() {
        return metadata;
    }

    @Override
    public String toString() {
        return approvalRequired()
                ? "DatabaseUserPasswordDelivery(approvalRequired=true, approvalRequestId=" + approvalRequestId() + ")"
                : "DatabaseUserPasswordDelivery(username=" + username() + ", credentialVersion=" + credentialVersion() + ", password=" + password + ")";
    }
}
