package co.timefiber.corra.core.auth;

/** Supplies the access key a client exchanges for tokens. Implementations must be thread-safe. */
@FunctionalInterface
public interface CorraCredentialsProvider {
    /**
     * @return the credentials
     * @throws co.timefiber.corra.core.exception.CorraClientException if there are none
     */
    CorraCredentials resolveCredentials();
}
