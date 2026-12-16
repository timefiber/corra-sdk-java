package co.timefiber.corra.core.waiters;

import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.core.internal.Sleeper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Polls until an acceptor decides SUCCESS (returns) or FAILURE (throws {@link WaiterFailureException}),
 * or the attempts or time run out (throws {@link WaiterFailureException}). An exception no acceptor
 * matches is thrown as it is.
 *
 * @param <T> the polled response type
 */
public final class Waiter<T> {
    private final String name;
    private final List<WaiterAcceptor<T>> acceptors;
    private final int maxAttempts;
    private final Duration maxWait;
    private final Duration delay;
    private final Sleeper sleeper;

    private Waiter(Builder<T> b) {
        this.name = b.name;
        this.acceptors = new ArrayList<>(b.acceptors);
        this.maxAttempts = b.maxAttempts;
        this.maxWait = b.maxWait;
        this.delay = b.delay;
        this.sleeper = b.sleeper;
    }

    /**
     * @param name the waiter's name, for messages
     * @param <T> the response type
     * @return a builder
     */
    public static <T> Builder<T> builder(String name) {
        return new Builder<>(name);
    }

    /**
     * @param poll one poll
     * @param override overrides of the limits, or null
     * @return the result
     */
    public WaiterResponse<T> run(Supplier<T> poll, WaiterOverrideConfiguration override) {
        int attempts = override == null ? maxAttempts : override.maxAttempts().orElse(maxAttempts);
        Duration wait = override == null ? maxWait : override.maxWait().orElse(maxWait);
        Duration d = override == null ? delay : override.delay().orElse(delay);
        long deadline = System.nanoTime() + wait.toNanos();
        T last = null;
        for (int i = 1; ; i++) {
            WaiterState state = WaiterState.RETRY;
            try {
                T r = poll.get();
                last = r;
                for (WaiterAcceptor<T> a : acceptors) {
                    if (a.matches(r)) {
                        state = a.state();
                        if (state == WaiterState.SUCCESS) {
                            return new WaiterResponse<>(ResponseOrException.response(r), i);
                        }
                        if (state == WaiterState.FAILURE) {
                            String why = a.message(r).orElse("it reached a state it cannot leave");
                            throw new WaiterFailureException(name + " stopped after " + i + " poll(s): " + why, r);
                        }
                        break;
                    }
                }
            } catch (WaiterFailureException e) {
                throw e;
            } catch (RuntimeException e) {
                WaiterAcceptor<T> match = null;
                for (WaiterAcceptor<T> a : acceptors) {
                    if (a.matches(e)) {
                        match = a;
                        break;
                    }
                }
                if (match == null) {
                    throw e;
                }
                if (match.state() == WaiterState.SUCCESS) {
                    return new WaiterResponse<>(ResponseOrException.exception(e), i);
                }
            }
            if (i >= attempts) {
                throw new WaiterFailureException(name + " gave up after " + i + " poll(s) (maxAttempts " + attempts + ").", last);
            }
            long left = deadline - System.nanoTime();
            if (left <= 0) {
                throw new WaiterFailureException(name + " gave up after " + wait + " (" + i + " poll(s)).", last);
            }
            sleeper.sleep(Duration.ofNanos(Math.min(d.toNanos(), left)));
        }
    }

    /**
     * Builds a {@link Waiter}.
     *
     * @param <T> the response type
     */
    public static final class Builder<T> {
        private final String name;
        private final List<WaiterAcceptor<T>> acceptors = new ArrayList<>();
        private int maxAttempts = 120;
        private Duration maxWait = Duration.ofMinutes(30);
        private Duration delay = Duration.ofSeconds(15);
        private Sleeper sleeper = Sleeper.SYSTEM;

        private Builder(String name) {
            this.name = name;
        }

        /**
         * @param a an acceptor, tried in the order added
         * @return this
         */
        public Builder<T> addAcceptor(WaiterAcceptor<T> a) { acceptors.add(Objects.requireNonNull(a)); return this; }
        /**
         * @param v the default maximum polls
         * @return this
         */
        public Builder<T> maxAttempts(int v) { this.maxAttempts = v; return this; }
        /**
         * @param v the default longest wait
         * @return this
         */
        public Builder<T> maxWait(Duration v) { this.maxWait = Objects.requireNonNull(v); return this; }
        /**
         * @param v the default delay between polls
         * @return this
         */
        public Builder<T> delay(Duration v) { this.delay = Objects.requireNonNull(v); return this; }
        /**
         * @param v how to wait (tests)
         * @return this
         */
        public Builder<T> sleeper(Sleeper v) { this.sleeper = Objects.requireNonNull(v); return this; }

        /** @return the waiter */
        public Waiter<T> build() {
            return new Waiter<>(this);
        }
    }
}
