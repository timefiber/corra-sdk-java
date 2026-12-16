package co.timefiber.corra.core.exception;

/**
 * The credentials or token were not accepted.
 *
 * <p>The category of refusals answered with HTTP 401, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class AuthenticationException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public AuthenticationException(CorraServiceException.Builder b) {
        super(b);
    }
}
