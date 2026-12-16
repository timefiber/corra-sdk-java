package co.timefiber.corra.core.client;

import co.timefiber.corra.core.retry.RetryPolicy;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Advanced client settings: retries, timeouts, extra headers, the application id in the user agent,
 * and whether planned operations may be called.
 *
 * <pre>{@code
 * DataWarehouseClient dw = DataWarehouseClient.builder()
 *     .overrideConfiguration(c -> c
 *         .retryPolicy(RetryPolicy.builder().maxAttempts(8).build())
 *         .apiCallAttemptTimeout(Duration.ofSeconds(60))
 *         .apiCallTimeout(Duration.ofMinutes(5)))
 *     .build();
 * }</pre>
 */
public final class ClientOverrideConfiguration {
    private final RetryPolicy retryPolicy;
    private final Duration apiCallTimeout;
    private final Duration apiCallAttemptTimeout;
    private final Map<String, String> headers;
    private final String applicationId;
    private final boolean enablePlannedOperations;
    private final boolean retryPolicySet;
    private final boolean attemptTimeoutSet;
    private final boolean enablePlannedOperationsSet;

    private ClientOverrideConfiguration(Builder b) {
        this.retryPolicy = b.retryPolicy;
        this.apiCallTimeout = b.apiCallTimeout;
        this.apiCallAttemptTimeout = b.apiCallAttemptTimeout;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(b.headers));
        this.applicationId = b.applicationId;
        this.enablePlannedOperations = b.enablePlannedOperations;
        this.retryPolicySet = b.retryPolicySet;
        this.attemptTimeoutSet = b.attemptTimeoutSet;
        this.enablePlannedOperationsSet = b.enablePlannedOperationsSet;
    }

    /** @return a builder with the defaults */
    public static Builder builder() {
        return new Builder();
    }

    /** @return a builder with these values */
    public Builder toBuilder() {
        Builder b = new Builder();
        b.retryPolicy = retryPolicy;
        b.apiCallTimeout = apiCallTimeout;
        b.apiCallAttemptTimeout = apiCallAttemptTimeout;
        b.headers.putAll(headers);
        b.applicationId = applicationId;
        b.enablePlannedOperations = enablePlannedOperations;
        b.retryPolicySet = retryPolicySet;
        b.attemptTimeoutSet = attemptTimeoutSet;
        b.enablePlannedOperationsSet = enablePlannedOperationsSet;
        return b;
    }

    /** @return the retry policy (default: {@link RetryPolicy#defaultPolicy()}) */
    public RetryPolicy retryPolicy() {
        return retryPolicy;
    }

    /** @return the limit for a whole call including retries, or null for none */
    public Duration apiCallTimeout() {
        return apiCallTimeout;
    }

    /** @return the limit for one HTTP attempt (default 60 s) */
    public Duration apiCallAttemptTimeout() {
        return apiCallAttemptTimeout;
    }

    /** @return headers added to every request */
    public Map<String, String> headers() {
        return headers;
    }

    /** @return the application id appended to the user agent, or null */
    public String applicationId() {
        return applicationId;
    }

    /** @return whether the retry policy was set in code (else CORRA_MAX_ATTEMPTS / max_attempts may apply) */
    public boolean retryPolicyIsSet() {
        return retryPolicySet;
    }

    /** @return whether the attempt timeout was set in code (else CORRA_READ_TIMEOUT / read_timeout may apply) */
    public boolean apiCallAttemptTimeoutIsSet() {
        return attemptTimeoutSet;
    }

    /** @return whether operations marked planned may be called */
    public boolean enablePlannedOperations() {
        return enablePlannedOperations;
    }

    /** @return whether enablePlannedOperations was set in code (it then wins over CORRA_ENABLE_PLANNED_OPERATIONS) */
    public boolean enablePlannedOperationsIsSet() {
        return enablePlannedOperationsSet;
    }

    /** Builds a {@link ClientOverrideConfiguration}. */
    public static final class Builder {
        private RetryPolicy retryPolicy = RetryPolicy.defaultPolicy();
        private Duration apiCallTimeout;
        private Duration apiCallAttemptTimeout = Duration.ofSeconds(60);
        private final Map<String, String> headers = new LinkedHashMap<>();
        private String applicationId;
        private boolean enablePlannedOperations;
        private boolean retryPolicySet;
        private boolean attemptTimeoutSet;
        private boolean enablePlannedOperationsSet;

        private Builder() {
        }

        /**
         * @param v the retry policy
         * @return this
         */
        public Builder retryPolicy(RetryPolicy v) {
            this.retryPolicy = Objects.requireNonNull(v, "retryPolicy");
            this.retryPolicySet = true;
            return this;
        }

        /**
         * Shorthand for a default policy with this many attempts in all.
         *
         * @param maxAttempts attempts in all (1 = no retries)
         * @return this
         */
        public Builder maxAttempts(int maxAttempts) {
            this.retryPolicy = retryPolicy.toBuilder().maxAttempts(maxAttempts).build();
            this.retryPolicySet = true;
            return this;
        }

        /**
         * @param v the limit for a whole call including retries
         * @return this
         */
        public Builder apiCallTimeout(Duration v) {
            this.apiCallTimeout = v;
            return this;
        }

        /**
         * @param v the limit for one HTTP attempt
         * @return this
         */
        public Builder apiCallAttemptTimeout(Duration v) {
            this.apiCallAttemptTimeout = Objects.requireNonNull(v, "apiCallAttemptTimeout");
            this.attemptTimeoutSet = true;
            return this;
        }

        /**
         * @param name a header name (not Authorization)
         * @param value its value
         * @return this
         */
        public Builder putHeader(String name, String value) {
            if ("authorization".equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("The SDK sets Authorization itself.");
            }
            headers.put(name, value);
            return this;
        }

        /**
         * @param v an id for your application, added to the user agent
         * @return this
         */
        public Builder applicationId(String v) {
            this.applicationId = v;
            return this;
        }

        /**
         * Allows operations marked {@code x-corra-availability: planned}. Without it they throw
         * {@link co.timefiber.corra.core.exception.OperationNotAvailableException} before sending. Default:
         * {@code CORRA_ENABLE_PLANNED_OPERATIONS} (or {@code enable_planned_operations} in {@code ~/.corra/config}),
         * else false.
         *
         * @param v true to allow them
         * @return this
         */
        public Builder enablePlannedOperations(boolean v) {
            this.enablePlannedOperations = v;
            this.enablePlannedOperationsSet = true;
            return this;
        }

        /** @return the configuration */
        public ClientOverrideConfiguration build() {
            return new ClientOverrideConfiguration(this);
        }
    }
}
