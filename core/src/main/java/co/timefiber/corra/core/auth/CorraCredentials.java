package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;
import java.util.Objects;

/**
 * A Corra account access key: the access key ID ({@code CAK} + 17 characters) and the secret access
 * key (40 characters). {@link #toString()} never shows the secret.
 */
public final class CorraCredentials {
    private final String accessKeyId;
    private final String secretAccessKey;

    private CorraCredentials(String accessKeyId, String secretAccessKey) {
        this.accessKeyId = accessKeyId;
        this.secretAccessKey = secretAccessKey;
    }

    /**
     * @param accessKeyId the access key ID
     * @param secretAccessKey the secret access key
     * @return the credentials
     * @throws CorraClientException if either is empty
     */
    public static CorraCredentials create(String accessKeyId, String secretAccessKey) {
        if (accessKeyId == null || accessKeyId.trim().isEmpty()) {
            throw new CorraClientException("The access key ID is empty.");
        }
        if (secretAccessKey == null || secretAccessKey.trim().isEmpty()) {
            throw new CorraClientException("The secret access key is empty.");
        }
        return new CorraCredentials(accessKeyId.trim(), secretAccessKey.trim());
    }

    /** @return the access key ID */
    public String accessKeyId() {
        return accessKeyId;
    }

    /** @return the secret access key: never log it */
    public String secretAccessKey() {
        return secretAccessKey;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CorraCredentials)) {
            return false;
        }
        CorraCredentials c = (CorraCredentials) o;
        return accessKeyId.equals(c.accessKeyId) && secretAccessKey.equals(c.secretAccessKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accessKeyId, secretAccessKey);
    }

    @Override
    public String toString() {
        return "CorraCredentials(accessKeyId=" + accessKeyId + ", secretAccessKey=*** redacted ***)";
    }
}
