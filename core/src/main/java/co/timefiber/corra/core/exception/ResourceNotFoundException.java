package co.timefiber.corra.core.exception;

/**
 * The resource does not exist, is not visible to the caller, or is gone.
 *
 * <p>The category of refusals answered with HTTP 404 or 410, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class ResourceNotFoundException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public ResourceNotFoundException(CorraServiceException.Builder b) {
        super(b);
    }
}
