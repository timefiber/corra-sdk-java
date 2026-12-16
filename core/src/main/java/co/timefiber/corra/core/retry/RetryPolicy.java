package co.timefiber.corra.core.retry;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * How the SDK retries a call.
 *
 * <p>Always retried: a connection that could not be opened, 429 and 503. Retried only for an
 * idempotent call (GET, HEAD, PUT, DELETE, an operation marked {@code x-corra-idempotent: true}, or a
 * call carrying an {@code Idempotency-Key}, which the SDK adds per logical call and reuses on every
 * retry): 500, 502, 504 and read timeouts. A 409 {@code IDEMPOTENCY_KEY_IN_USE} (Corra DBaaS:
 * {@code idempotency_request_in_progress}) is retried with the same key after its Retry-After. Never
 * retried: any other 4xx.
 *
 * <p>Between attempts the SDK waits a random time up to {@code min(maxBackoff, baseDelay * 2^n)}
 * ("full jitter"), or what Corra asked for in {@code Retry-After} / {@code retry_after_seconds},
 * whichever is longer. When Corra asks for more than {@link Builder#maxRetryAfter(Duration)} (default
 * 120 seconds) the SDK does not wait: it throws the refusal at once. The default is 5 attempts in all,
 * a base delay of 0.5 seconds and a maximum back-off of 20 seconds.
 */
public final class RetryPolicy {
    private static final RetryPolicy DEFAULT = builder().build();
    private static final RetryPolicy NONE = builder().maxAttempts(1).build();

    private final int maxAttempts;
    private final Duration baseDelay;
    private final Duration maxBackoff;
    private final Duration maxRetryAfter;

    private RetryPolicy(Builder b) {
        this.maxAttempts = b.maxAttempts;
        this.baseDelay = b.baseDelay;
        this.maxBackoff = b.maxBackoff;
        this.maxRetryAfter = b.maxRetryAfter;
    }

    /** @return 5 attempts, full jitter, 0.5 s base, 20 s maximum back-off, Retry-After honoured up to 120 s */
    public static RetryPolicy defaultPolicy() {
        return DEFAULT;
    }

    /** @return one attempt, no retries */
    public static RetryPolicy none() {
        return NONE;
    }

    /** @return a builder starting from the defaults */
    public static Builder builder() {
        return new Builder();
    }

    /** @return a builder with this policy's values */
    public Builder toBuilder() {
        return new Builder().maxAttempts(maxAttempts).baseDelay(baseDelay).maxBackoff(maxBackoff).maxRetryAfter(maxRetryAfter);
    }

    /** @return the number of attempts in all, including the first */
    public int maxAttempts() {
        return maxAttempts;
    }

    /** @return the base delay */
    public Duration baseDelay() {
        return baseDelay;
    }

    /** @return the longest back-off */
    public Duration maxBackoff() {
        return maxBackoff;
    }

    /** @return the longest Retry-After the SDK honours */
    public Duration maxRetryAfter() {
        return maxRetryAfter;
    }

    /**
     * @param retriesSoFar how many retries were made already (0 before the first retry)
     * @param retryAfter what Corra asked for, or null
     * @return how long to wait before the next attempt
     */
    public Duration delayBeforeRetry(int retriesSoFar, Duration retryAfter) {
        long cap = maxBackoff.toMillis();
        long exp = baseDelay.toMillis() * (1L << Math.min(retriesSoFar, 20));
        long ceiling = Math.max(1, Math.min(cap, exp));
        long jittered = ThreadLocalRandom.current().nextLong(ceiling + 1);
        if (retryAfter != null && !retryAfter.isNegative()) {
            long ra = Math.min(retryAfter.toMillis(), maxRetryAfter.toMillis());
            return Duration.ofMillis(Math.max(ra, jittered));
        }
        return Duration.ofMillis(jittered);
    }

    /**
     * @param retryAfter what Corra asked for, or null
     * @return true when Corra asked for a longer wait than {@link #maxRetryAfter()}: the SDK then throws at once
     */
    public boolean retryAfterTooLong(Duration retryAfter) {
        return retryAfter != null && retryAfter.compareTo(maxRetryAfter) > 0;
    }

    @Override
    public String toString() {
        return "RetryPolicy(maxAttempts=" + maxAttempts + ", baseDelay=" + baseDelay + ", maxBackoff=" + maxBackoff + ")";
    }

    /** Builds a {@link RetryPolicy}. */
    public static final class Builder {
        private int maxAttempts = 5;
        private Duration baseDelay = Duration.ofMillis(500);
        private Duration maxBackoff = Duration.ofSeconds(20);
        private Duration maxRetryAfter = Duration.ofSeconds(120);

        private Builder() {
        }

        /**
         * @param v attempts in all (1 = no retries)
         * @return this
         */
        public Builder maxAttempts(int v) {
            if (v < 1) {
                throw new IllegalArgumentException("maxAttempts must be at least 1");
            }
            this.maxAttempts = v;
            return this;
        }

        /**
         * @param v the base delay
         * @return this
         */
        public Builder baseDelay(Duration v) {
            this.baseDelay = Objects.requireNonNull(v);
            return this;
        }

        /**
         * @param v the longest back-off
         * @return this
         */
        public Builder maxBackoff(Duration v) {
            this.maxBackoff = Objects.requireNonNull(v);
            return this;
        }

        /**
         * @param v the longest Retry-After honoured
         * @return this
         */
        public Builder maxRetryAfter(Duration v) {
            this.maxRetryAfter = Objects.requireNonNull(v);
            return this;
        }

        /** @return the policy */
        public RetryPolicy build() {
            return new RetryPolicy(this);
        }
    }
}
