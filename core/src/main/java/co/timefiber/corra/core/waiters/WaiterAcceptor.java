package co.timefiber.corra.core.waiters;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Matches one poll's response or exception to a {@link WaiterState}.
 *
 * @param <T> the response type
 */
public final class WaiterAcceptor<T> {
    private final WaiterState state;
    private final Predicate<T> onResponse;
    private final Predicate<Throwable> onException;
    private final Function<T, String> message;

    private WaiterAcceptor(WaiterState state, Predicate<T> onResponse, Predicate<Throwable> onException, Function<T, String> message) {
        this.state = state;
        this.onResponse = onResponse;
        this.onException = onException;
        this.message = message;
    }

    /**
     * @param p the test
     * @param <T> the response type
     * @return succeed when the response matches
     */
    public static <T> WaiterAcceptor<T> successOnResponse(Predicate<T> p) {
        return new WaiterAcceptor<>(WaiterState.SUCCESS, p, null, null);
    }

    /**
     * @param p the test
     * @param message why it failed
     * @param <T> the response type
     * @return fail when the response matches
     */
    public static <T> WaiterAcceptor<T> failureOnResponse(Predicate<T> p, Function<T, String> message) {
        return new WaiterAcceptor<>(WaiterState.FAILURE, p, null, message);
    }

    /**
     * @param p the test
     * @param <T> the response type
     * @return keep polling when the response matches
     */
    public static <T> WaiterAcceptor<T> retryOnResponse(Predicate<T> p) {
        return new WaiterAcceptor<>(WaiterState.RETRY, p, null, null);
    }

    /**
     * @param p the test
     * @param <T> the response type
     * @return keep polling when the exception matches
     */
    public static <T> WaiterAcceptor<T> retryOnException(Predicate<Throwable> p) {
        return new WaiterAcceptor<>(WaiterState.RETRY, null, p, null);
    }

    /**
     * @param p the test
     * @param <T> the response type
     * @return succeed when the exception matches
     */
    public static <T> WaiterAcceptor<T> successOnException(Predicate<Throwable> p) {
        return new WaiterAcceptor<>(WaiterState.SUCCESS, null, p, null);
    }

    /** @return the state this acceptor decides */
    public WaiterState state() {
        return state;
    }

    boolean matches(T response) {
        return onResponse != null && onResponse.test(response);
    }

    boolean matches(Throwable t) {
        return onException != null && onException.test(t);
    }

    Optional<String> message(T response) {
        return message == null ? Optional.empty() : Optional.ofNullable(message.apply(response));
    }
}
