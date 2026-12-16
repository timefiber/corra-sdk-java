package co.timefiber.corra.core.waiters;

/**
 * The result of a successful wait.
 *
 * @param <T> the response type
 */
public final class WaiterResponse<T> {
    private final ResponseOrException<T> matched;
    private final int attemptsExecuted;

    WaiterResponse(ResponseOrException<T> matched, int attemptsExecuted) {
        this.matched = matched;
        this.attemptsExecuted = attemptsExecuted;
    }

    /** @return what ended the wait */
    public ResponseOrException<T> matched() {
        return matched;
    }

    /** @return how many polls were made */
    public int attemptsExecuted() {
        return attemptsExecuted;
    }
}
