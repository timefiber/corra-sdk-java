package co.timefiber.corra.core.exception;

/**
 * The request conflicts with the resource's current state.
 *
 * <p>The category of refusals answered with HTTP 409, 412 or 428, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class ConflictException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public ConflictException(CorraServiceException.Builder b) {
        super(b);
    }
}
