package co.timefiber.corra.core.waiters;

/** What an acceptor decides about one poll. */
public enum WaiterState {
    /** The state waited for: stop and return. */
    SUCCESS,
    /** A state the resource will not leave for the one waited for: stop with an exception. */
    FAILURE,
    /** Not yet: poll again. */
    RETRY
}
