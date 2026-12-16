package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;

/** Reads the system properties {@code corra.accessKeyId} and {@code corra.secretAccessKey}. */
public final class SystemPropertyCredentialsProvider implements CorraCredentialsProvider {
    /** The access key ID property. */
    public static final String ACCESS_KEY_ID = "corra.accessKeyId";
    /** The secret access key property. */
    public static final String SECRET_ACCESS_KEY = "corra.secretAccessKey";

    private SystemPropertyCredentialsProvider() {
    }

    /** @return the provider */
    public static SystemPropertyCredentialsProvider create() {
        return new SystemPropertyCredentialsProvider();
    }

    @Override
    public CorraCredentials resolveCredentials() {
        String id = System.getProperty(ACCESS_KEY_ID);
        String secret = System.getProperty(SECRET_ACCESS_KEY);
        if (id == null || id.trim().isEmpty() || secret == null || secret.trim().isEmpty()) {
            throw new CorraClientException("System properties " + ACCESS_KEY_ID + " and " + SECRET_ACCESS_KEY + " are not both set.");
        }
        return CorraCredentials.create(id, secret);
    }

    @Override
    public String toString() {
        return "SystemPropertyCredentialsProvider";
    }
}
