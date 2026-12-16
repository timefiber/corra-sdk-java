package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.SystemSettings;

/** Reads the environment variables {@code CORRA_ACCESS_KEY_ID} and {@code CORRA_SECRET_ACCESS_KEY}. */
public final class EnvironmentVariableCredentialsProvider implements CorraCredentialsProvider {
    /** The access key ID variable. */
    public static final String ACCESS_KEY_ID = "CORRA_ACCESS_KEY_ID";
    /** The secret access key variable. */
    public static final String SECRET_ACCESS_KEY = "CORRA_SECRET_ACCESS_KEY";

    private final SystemSettings settings;

    private EnvironmentVariableCredentialsProvider(SystemSettings settings) {
        this.settings = settings;
    }

    /** @return the provider */
    public static EnvironmentVariableCredentialsProvider create() {
        return new EnvironmentVariableCredentialsProvider(SystemSettings.system());
    }

    /**
     * For tests: read from these settings instead of the process environment.
     *
     * @param settings the settings
     * @return the provider
     */
    public static EnvironmentVariableCredentialsProvider create(SystemSettings settings) {
        return new EnvironmentVariableCredentialsProvider(settings);
    }

    @Override
    public CorraCredentials resolveCredentials() {
        String id = settings.env(ACCESS_KEY_ID);
        String secret = settings.env(SECRET_ACCESS_KEY);
        if (id == null || id.trim().isEmpty() || secret == null || secret.trim().isEmpty()) {
            throw new CorraClientException("Environment variables " + ACCESS_KEY_ID + " and " + SECRET_ACCESS_KEY + " are not both set.");
        }
        return CorraCredentials.create(id, secret);
    }

    @Override
    public String toString() {
        return "EnvironmentVariableCredentialsProvider";
    }
}
