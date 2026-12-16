package co.timefiber.corra.core.exception;

/** The base of every exception the Corra SDK throws. */
public class CorraException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * @param message what went wrong
     * @param cause the cause, or null
     */
    public CorraException(String message, Throwable cause) {
        super(message, cause);
    }

    /** @param message what went wrong */
    public CorraException(String message) {
        super(message);
    }

    /** @return true if repeating the call later may succeed */
    public boolean retryable() {
        return false;
    }
}
