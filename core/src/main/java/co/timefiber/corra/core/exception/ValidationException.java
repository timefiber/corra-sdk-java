package co.timefiber.corra.core.exception;

/**
 * The request is not valid (a parameter, the body, a size or a media type).
 *
 * <p>The category of refusals answered with HTTP 400, 413, 415 or 422, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class ValidationException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public ValidationException(CorraServiceException.Builder b) {
        super(b);
    }
}
