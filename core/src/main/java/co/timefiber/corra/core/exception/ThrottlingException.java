package co.timefiber.corra.core.exception;

/**
 * Too many requests: slow down (the SDK already retried, honouring Retry-After).
 *
 * <p>The category of refusals answered with HTTP 429, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class ThrottlingException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public ThrottlingException(CorraServiceException.Builder b) {
        super(b);
    }
}
