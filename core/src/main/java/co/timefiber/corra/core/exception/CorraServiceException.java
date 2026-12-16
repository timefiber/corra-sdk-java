package co.timefiber.corra.core.exception;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Corra answered the request with a refusal (an HTTP status of 400 or more).
 *
 * <p>Branch on {@link #errorCode()}: it is stable ({@code FOLDER_NOT_PERMITTED},
 * {@code permission_denied}, ...). Each product has a subclass per known code (for example
 * {@code FolderNotPermittedException}); a code this SDK version does not know is thrown as the
 * product's base exception, so handle it by {@link #statusCode()}. {@link #getMessage()} is for
 * people. Quote {@link #requestId()} to Timefiber support.
 *
 * <p>Every per-code class extends one of the eight categories shared by all Corra products
 * ({@link ValidationException}, {@link AuthenticationException}, {@link PaymentRequiredException},
 * {@link AccessDeniedException}, {@link ResourceNotFoundException}, {@link ConflictException},
 * {@link ThrottlingException}, {@link ServiceUnavailableException}), so one {@code catch} handles a whole kind
 * of refusal. RFC 9457 problem answers (Corra DBaaS) also fill {@link #errors()}, {@link #retryAfterSeconds()},
 * {@link #requiredPermission()} and the answer's own {@code retryable}.
 */
public class CorraServiceException extends CorraException {
    private static final long serialVersionUID = 1L;

    private final String serviceName;
    private final int statusCode;
    private final String errorCode;
    private final String errorMessage;
    private final transient Map<String, Object> details;
    private final String requestId;
    private final Duration retryAfter;
    private final transient List<FieldError> errors;
    private final Boolean problemRetryable;
    private final Integer retryAfterSeconds;
    private final String requiredPermission;

    /** @param b the exception's values */
    protected CorraServiceException(Builder b) {
        super(format(b), b.cause);
        this.serviceName = b.serviceName;
        this.statusCode = b.statusCode;
        this.errorCode = b.errorCode;
        this.errorMessage = b.errorMessage;
        this.details = b.details == null ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(b.details));
        this.requestId = b.requestId;
        this.retryAfter = b.retryAfter;
        this.errors = b.errors == null ? Collections.<FieldError>emptyList() : Collections.unmodifiableList(new ArrayList<>(b.errors));
        this.problemRetryable = b.problemRetryable;
        this.retryAfterSeconds = b.retryAfterSeconds;
        this.requiredPermission = b.requiredPermission;
    }

    /**
     * The category class for an HTTP status, shared by every Corra product.
     *
     * @param status the HTTP status
     * @return the category's constructor, or null when the status has no category
     */
    public static Function<Builder, CorraServiceException> categoryFor(int status) {
        switch (status) {
            case 400:
            case 413:
            case 415:
            case 422:
                return ValidationException::new;
            case 401:
                return AuthenticationException::new;
            case 402:
                return PaymentRequiredException::new;
            case 403:
                return AccessDeniedException::new;
            case 404:
            case 410:
                return ResourceNotFoundException::new;
            case 409:
            case 412:
            case 428:
                return ConflictException::new;
            case 429:
                return ThrottlingException::new;
            default:
                return status >= 500 && status <= 599 ? ServiceUnavailableException::new : null;
        }
    }

    private static String format(Builder b) {
        StringBuilder s = new StringBuilder();
        s.append(b.errorMessage == null || b.errorMessage.isEmpty() ? "Corra refused the request" : b.errorMessage);
        s.append(" (Service: ").append(b.serviceName == null ? "Corra" : b.serviceName);
        s.append(", Status Code: ").append(b.statusCode);
        if (b.errorCode != null) {
            s.append(", Error Code: ").append(b.errorCode);
        }
        s.append(", Request ID: ").append(b.requestId == null ? "none" : b.requestId).append(')');
        return s.toString();
    }

    /** @return a builder for a generic service exception */
    public static Builder builder() {
        return new Builder();
    }

    /** @return the product that refused, for example "Corra Data Warehouse" */
    public String serviceName() {
        return serviceName;
    }

    /** @return the HTTP status */
    public int statusCode() {
        return statusCode;
    }

    /** @return the stable error code, or null when Corra sent none */
    public String errorCode() {
        return errorCode;
    }

    /** @return Corra's message, for people */
    public String errorMessage() {
        return errorMessage;
    }

    /** @return the refusal's details (for example {@code fields}, {@code folder}); never null */
    public Map<String, Object> details() {
        return details == null ? Collections.emptyMap() : details;
    }

    /** @return the request id; quote it to Timefiber support */
    public String requestId() {
        return requestId;
    }

    /** @return how long Corra asked the caller to wait before retrying, or null */
    public Duration retryAfter() {
        return retryAfter;
    }

    /**
     * @return the answer's own {@code retryable} when it sent one (RFC 9457 problems), otherwise true for a
     *     status that may succeed later: 429, 500, 502, 503, 504
     */
    @Override
    public boolean retryable() {
        if (problemRetryable != null) {
            return problemRetryable;
        }
        return statusCode == 429 || statusCode == 500 || statusCode == 502 || statusCode == 503 || statusCode == 504;
    }

    /** @return the field-level problems ({@code errors[]}) of the refusal; empty when Corra sent none */
    public List<FieldError> errors() {
        return errors == null ? Collections.<FieldError>emptyList() : errors;
    }

    /** @return the {@code retry_after_seconds} the answer carried, or null */
    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** @return the permission the caller lacks ({@code required_permission} on {@code permission_denied}), or null */
    public String requiredPermission() {
        return requiredPermission;
    }

    /** @return true for 429 or a throttling code */
    public boolean isThrottling() {
        return statusCode == 429;
    }

    /** The values of a service exception. */
    public static class Builder {
        private String serviceName;
        private int statusCode;
        private String errorCode;
        private String errorMessage;
        private Map<String, Object> details;
        private String requestId;
        private Duration retryAfter;
        private Throwable cause;
        private List<FieldError> errors;
        private Boolean problemRetryable;
        private Integer retryAfterSeconds;
        private String requiredPermission;

        /** For subclasses and the SDK. */
        public Builder() {
        }

        /**
         * @param v the product name
         * @return this
         */
        public Builder serviceName(String v) { this.serviceName = v; return this; }
        /**
         * @param v the HTTP status
         * @return this
         */
        public Builder statusCode(int v) { this.statusCode = v; return this; }
        /**
         * @param v the error code
         * @return this
         */
        public Builder errorCode(String v) { this.errorCode = v; return this; }
        /**
         * @param v the message
         * @return this
         */
        public Builder errorMessage(String v) { this.errorMessage = v; return this; }
        /**
         * @param v the details
         * @return this
         */
        public Builder details(Map<String, Object> v) { this.details = v; return this; }
        /**
         * @param v the request id
         * @return this
         */
        public Builder requestId(String v) { this.requestId = v; return this; }
        /**
         * @param v the wait Corra asked for
         * @return this
         */
        public Builder retryAfter(Duration v) { this.retryAfter = v; return this; }
        /**
         * @param v the cause
         * @return this
         */
        public Builder cause(Throwable v) { this.cause = v; return this; }
        /**
         * @param v the field-level problems
         * @return this
         */
        public Builder errors(List<FieldError> v) { this.errors = v; return this; }
        /**
         * @param v the answer's own retryable flag, or null
         * @return this
         */
        public Builder problemRetryable(Boolean v) { this.problemRetryable = v; return this; }
        /**
         * @param v the answer's retry_after_seconds, or null
         * @return this
         */
        public Builder retryAfterSeconds(Integer v) { this.retryAfterSeconds = v; return this; }
        /**
         * @param v the permission the caller lacks, or null
         * @return this
         */
        public Builder requiredPermission(String v) { this.requiredPermission = v; return this; }
        /** @return the wait Corra asked for, so far */
        public Duration retryAfter() { return retryAfter; }

        /** @return the error code set so far */
        public String errorCode() { return errorCode; }
        /** @return the HTTP status set so far */
        public int statusCode() { return statusCode; }

        /** @return the category exception for the status (a generic service exception when it has none) */
        public CorraServiceException build() {
            Function<Builder, CorraServiceException> c = categoryFor(statusCode);
            return c == null ? new CorraServiceException(this) : c.apply(this);
        }
    }
}
