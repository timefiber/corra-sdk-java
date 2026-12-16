package co.timefiber.corra.core.waiters;

import java.time.Duration;
import java.util.Optional;

/**
 * Overrides a waiter's limits: the number of polls, the total time and the delay between polls.
 * Each waiter has its own defaults (see its Javadoc).
 */
public final class WaiterOverrideConfiguration {
    private final Integer maxAttempts;
    private final Duration maxWait;
    private final Duration delay;

    private WaiterOverrideConfiguration(Builder b) {
        this.maxAttempts = b.maxAttempts;
        this.maxWait = b.maxWait;
        this.delay = b.delay;
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /** @return the maximum number of polls */
    public Optional<Integer> maxAttempts() {
        return Optional.ofNullable(maxAttempts);
    }

    /** @return the longest total wait */
    public Optional<Duration> maxWait() {
        return Optional.ofNullable(maxWait);
    }

    /** @return the delay between polls */
    public Optional<Duration> delay() {
        return Optional.ofNullable(delay);
    }

    /** Builds a {@link WaiterOverrideConfiguration}. */
    public static final class Builder {
        private Integer maxAttempts;
        private Duration maxWait;
        private Duration delay;

        private Builder() {
        }

        /**
         * @param v the maximum number of polls
         * @return this
         */
        public Builder maxAttempts(int v) { this.maxAttempts = v; return this; }
        /**
         * @param v the longest total wait
         * @return this
         */
        public Builder maxWait(Duration v) { this.maxWait = v; return this; }
        /**
         * @param v the delay between polls
         * @return this
         */
        public Builder delay(Duration v) { this.delay = v; return this; }

        /** @return the configuration */
        public WaiterOverrideConfiguration build() {
            return new WaiterOverrideConfiguration(this);
        }
    }
}
