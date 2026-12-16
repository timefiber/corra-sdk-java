package co.timefiber.corra.core;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What Corra said about a response besides its body: the request id, the HTTP status, whether an
 * idempotent retry was answered with the first result, the rate limit, a deprecation notice, and the headers.
 * Every response has it: {@code response.responseMetadata()}.
 */
public final class ResponseMetadata {
    private static final ResponseMetadata EMPTY = new ResponseMetadata(0, null, Collections.emptyMap());

    private final int statusCode;
    private final String requestId;
    private final Map<String, List<String>> headers;
    private final boolean idempotencyReplayed;
    private final RateLimit rateLimit;
    private final Deprecation deprecation;

    private ResponseMetadata(int statusCode, String requestId, Map<String, List<String>> headers) {
        this.statusCode = statusCode;
        this.requestId = requestId;
        TreeMap<String, List<String>> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        h.putAll(headers);
        this.headers = Collections.unmodifiableMap(h);
        String replay = first(h, "Idempotency-Replayed");
        if (replay == null) {
            replay = first(h, "Idempotent-Replayed"); // Corra DBaaS also sends this name
        }
        this.idempotencyReplayed = replay != null && replay.trim().equalsIgnoreCase("true");
        this.rateLimit = RateLimit.parse(h).orElse(null);
        this.deprecation = Deprecation.parse(h).orElse(null);
    }

    private static String first(Map<String, List<String>> h, String name) {
        List<String> v = h.get(name);
        return v == null || v.isEmpty() ? null : v.get(0);
    }

    /**
     * @param statusCode the HTTP status
     * @param requestId the request id Corra gave the request, or null
     * @param headers the response headers
     * @return the metadata
     */
    public static ResponseMetadata of(int statusCode, String requestId, Map<String, List<String>> headers) {
        return new ResponseMetadata(statusCode, requestId, headers);
    }

    /** @return metadata for a response built in code (no HTTP exchange) */
    public static ResponseMetadata empty() {
        return EMPTY;
    }

    /** @return the HTTP status code, or 0 when the response was not received from Corra */
    public int statusCode() {
        return statusCode;
    }

    /** @return the request id ({@code X-Request-Id} / {@code Corra-Request-Id}); quote it to Timefiber support */
    public String requestId() {
        return requestId;
    }

    /**
     * @return true when Corra answered a retried call with the first call's result ({@code Idempotency-Replayed:
     *     true}, or Corra DBaaS's {@code Idempotent-Replayed: true}): nothing ran twice
     */
    public boolean idempotencyReplayed() {
        return idempotencyReplayed;
    }

    /** @return the rate limit Corra reported ({@code RateLimit-Policy} / {@code RateLimit}), if any */
    public Optional<RateLimit> rateLimit() {
        return Optional.ofNullable(rateLimit);
    }

    /** @return the deprecation notice ({@code Deprecation} / {@code Sunset} / {@code Link rel="deprecation"}), if any */
    public Optional<Deprecation> deprecation() {
        return Optional.ofNullable(deprecation);
    }

    /** @return every response header, names case-insensitive */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /**
     * @param name a header name (case-insensitive)
     * @return the header's first value
     */
    public Optional<String> header(String name) {
        List<String> v = headers.get(name.toLowerCase(Locale.ROOT));
        if (v == null) {
            v = headers.get(name);
        }
        return v == null || v.isEmpty() ? Optional.empty() : Optional.ofNullable(v.get(0));
    }

    @Override
    public String toString() {
        return "ResponseMetadata(statusCode=" + statusCode + ", requestId=" + requestId + ", idempotencyReplayed=" + idempotencyReplayed
                + (rateLimit == null ? "" : ", rateLimit=" + rateLimit) + (deprecation == null ? "" : ", deprecation=" + deprecation) + ")";
    }
}
