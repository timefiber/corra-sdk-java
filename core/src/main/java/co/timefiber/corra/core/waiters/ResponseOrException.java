package co.timefiber.corra.core.waiters;

import java.util.Optional;

/**
 * The response or the exception that ended a wait successfully.
 *
 * @param <T> the response type
 */
public final class ResponseOrException<T> {
    private final T response;
    private final Throwable exception;

    private ResponseOrException(T response, Throwable exception) {
        this.response = response;
        this.exception = exception;
    }

    /**
     * @param r the response
     * @param <T> the type
     * @return a response result
     */
    public static <T> ResponseOrException<T> response(T r) {
        return new ResponseOrException<>(r, null);
    }

    /**
     * @param t the exception
     * @param <T> the type
     * @return an exception result
     */
    public static <T> ResponseOrException<T> exception(Throwable t) {
        return new ResponseOrException<>(null, t);
    }

    /** @return the response, when the wait ended on a response */
    public Optional<T> response() {
        return Optional.ofNullable(response);
    }

    /** @return the exception, when the wait ended on an expected exception (for example "not found" for a deletion) */
    public Optional<Throwable> exception() {
        return Optional.ofNullable(exception);
    }
}
