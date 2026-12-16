package co.timefiber.corra.core.exception;

/**
 * The Corra account token endpoint refused to exchange the access key for a token. Its
 * {@link #errorCode()} is the OAuth 2.0 error (RFC 6749): {@code invalid_client} (an unknown,
 * wrong, revoked or expired access key), {@code invalid_target} (the key holds no role in this
 * product), {@code rate_limited}.
 */
public class TokenExchangeException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public TokenExchangeException(Builder b) {
        super(b);
    }
}
