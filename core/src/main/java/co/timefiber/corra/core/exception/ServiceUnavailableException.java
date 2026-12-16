package co.timefiber.corra.core.exception;

/**
 * Corra could not answer the request now (the SDK already retried where safe).
 *
 * <p>The category of refusals answered with HTTP 5xx, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class ServiceUnavailableException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public ServiceUnavailableException(CorraServiceException.Builder b) {
        super(b);
    }
}
