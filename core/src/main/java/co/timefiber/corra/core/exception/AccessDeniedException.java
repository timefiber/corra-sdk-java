package co.timefiber.corra.core.exception;

/**
 * The caller is not allowed to do this (roles, permissions, key constraints).
 *
 * <p>The category of refusals answered with HTTP 403, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class AccessDeniedException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public AccessDeniedException(CorraServiceException.Builder b) {
        super(b);
    }
}
