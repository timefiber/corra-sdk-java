package co.timefiber.corra.core.exception;

/** A waiter stopped: the resource reached a state it can no longer leave for the one waited for, or the wait timed out. */
public class WaiterFailureException extends CorraClientException {
    private static final long serialVersionUID = 1L;
    private final transient Object lastResponse;

    /**
     * @param message why the wait stopped
     * @param lastResponse the last response polled, or null
     */
    public WaiterFailureException(String message, Object lastResponse) {
        super(message);
        this.lastResponse = lastResponse;
    }

    /** @return the last response polled, or null */
    public Object lastResponse() {
        return lastResponse;
    }
}
