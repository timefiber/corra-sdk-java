package co.timefiber.corra.core.exception;

/**
 * The organisation's plan, credits or subscription do not allow the call.
 *
 * <p>The category of refusals answered with HTTP 402, in every Corra product. Each product's per-code
 * exception for such a code extends this class; a code this SDK version does not know is thrown as this
 * class itself.
 */
public class PaymentRequiredException extends CorraServiceException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public PaymentRequiredException(CorraServiceException.Builder b) {
        super(b);
    }
}
