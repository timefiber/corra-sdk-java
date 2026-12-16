package co.timefiber.corra.core.auth;

import java.util.Objects;

/** Always the same credentials, for example read from your own secret store. */
public final class StaticCredentialsProvider implements CorraCredentialsProvider {
    private final CorraCredentials credentials;

    private StaticCredentialsProvider(CorraCredentials credentials) {
        this.credentials = Objects.requireNonNull(credentials, "credentials");
    }

    /**
     * @param credentials the credentials
     * @return the provider
     */
    public static StaticCredentialsProvider create(CorraCredentials credentials) {
        return new StaticCredentialsProvider(credentials);
    }

    @Override
    public CorraCredentials resolveCredentials() {
        return credentials;
    }

    @Override
    public String toString() {
        return "StaticCredentialsProvider(" + credentials.accessKeyId() + ")";
    }
}
