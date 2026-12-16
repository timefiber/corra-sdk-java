package co.timefiber.corra.core.exception;

/**
 * No usable answer from Corra: missing or invalid credentials or configuration, a network failure
 * or timeout after every retry, or a check the SDK makes before sending (for example a required
 * parameter that is missing).
 */
public class CorraClientException extends CorraException {
    private static final long serialVersionUID = 1L;
    private final boolean retryable;

    /** @param message what went wrong */
    public CorraClientException(String message) {
        this(message, null, false);
    }

    /**
     * @param message what went wrong
     * @param cause the cause, or null
     */
    public CorraClientException(String message, Throwable cause) {
        this(message, cause, false);
    }

    /**
     * @param message what went wrong
     * @param cause the cause, or null
     * @param retryable whether the failure is transient (a network error)
     */
    public CorraClientException(String message, Throwable cause, boolean retryable) {
        super(message, cause);
        this.retryable = retryable;
    }

    @Override
    public boolean retryable() {
        return retryable;
    }
}
