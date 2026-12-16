package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.RequestBody;
import co.timefiber.corra.core.exception.CorraClientException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/** One logical call, as the generated client describes it. */
public final class HttpCall {
    final String operationName;
    final String method;
    final String path;
    final List<String[]> query;
    final Map<String, String> headers;
    final String autoIdempotencyHeader;
    final Map<String, String> defaultedHeaders;
    final Object jsonBody;
    final RequestBody rawBody;
    final boolean idempotent;
    final boolean hasIdempotencyKey;
    final boolean planned;
    final String accept;

    private HttpCall(Builder b) {
        this.operationName = b.operationName;
        this.method = b.method;
        this.path = b.path;
        this.query = b.query;
        this.headers = b.headers;
        this.autoIdempotencyHeader = b.autoIdempotencyHeader;
        this.defaultedHeaders = b.defaultedHeaders;
        this.jsonBody = b.jsonBody;
        this.rawBody = b.rawBody;
        this.idempotent = b.idempotent;
        this.hasIdempotencyKey = b.hasIdempotencyKey;
        this.planned = b.planned;
        this.accept = b.accept;
    }

    /**
     * @param operationName the contract's operationId
     * @param method the HTTP method
     * @param pathTemplate the path with {name} placeholders
     * @return a builder
     */
    public static Builder builder(String operationName, String method, String pathTemplate) {
        return new Builder(operationName, method, pathTemplate);
    }

    /** @return the operation name */
    public String operationName() {
        return operationName;
    }

    /** @return the path with parameters filled in (not the query) */
    public String path() {
        return path;
    }

    /** @return the encoded query string, without '?', or "" */
    public String queryString() {
        StringJoiner j = new StringJoiner("&");
        for (String[] kv : query) {
            j.add(enc(kv[0]) + "=" + enc(kv[1]));
        }
        return j.toString();
    }

    /**
     * @param v a parameter value
     * @return its text form: enums and times by their wire values
     */
    public static String format(Object v) {
        if (v instanceof Instant || v instanceof LocalDate) {
            return v.toString();
        }
        return String.valueOf(v);
    }

    static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Builds an {@link HttpCall}. */
    public static final class Builder {
        private final String operationName;
        private final String method;
        private String path;
        private final List<String[]> query = new ArrayList<>();
        private final Map<String, String> headers = new LinkedHashMap<>();
        private String autoIdempotencyHeader;
        private final Map<String, String> defaultedHeaders = new LinkedHashMap<>();
        private Object jsonBody;
        private RequestBody rawBody;
        private boolean idempotent;
        private boolean hasIdempotencyKey;
        private boolean planned;
        private String accept = "application/json";

        private Builder(String operationName, String method, String pathTemplate) {
            this.operationName = operationName;
            this.method = method;
            this.path = pathTemplate;
            this.idempotent = method.equals("GET") || method.equals("PUT") || method.equals("DELETE") || method.equals("HEAD");
        }

        /**
         * @param name the placeholder
         * @param value the value (required)
         * @return this
         */
        public Builder pathParam(String name, Object value) {
            if (value == null || format(value).isEmpty()) {
                throw new CorraClientException(operationName + ": the path parameter '" + name + "' is required.");
            }
            path = path.replace("{" + name + "}", enc(format(value)));
            return this;
        }

        /**
         * @param name the query parameter
         * @param value the value; null is left out, a collection is sent once per item
         * @return this
         */
        public Builder queryParam(String name, Object value) {
            return queryParam(name, value, true);
        }

        /**
         * @param name the query parameter
         * @param value the value; null is left out
         * @param explode for a collection: true sends name=a&amp;name=b, false sends name=a,b
         * @return this
         */
        public Builder queryParam(String name, Object value, boolean explode) {
            if (value == null) {
                return this;
            }
            if (value instanceof Collection) {
                Collection<?> c = (Collection<?>) value;
                if (c.isEmpty()) {
                    return this;
                }
                if (explode) {
                    for (Object o : c) {
                        query.add(new String[] {name, format(o)});
                    }
                } else {
                    StringJoiner j = new StringJoiner(",");
                    for (Object o : c) {
                        j.add(format(o));
                    }
                    query.add(new String[] {name, j.toString()});
                }
                return this;
            }
            query.add(new String[] {name, format(value)});
            return this;
        }

        /**
         * @param name a header
         * @param value its value; null is left out
         * @return this
         */
        public Builder header(String name, Object value) {
            if (value != null) {
                headers.put(name, format(value));
            }
            return this;
        }

        /**
         * An idempotency key header: the caller's value, or a random UUID made once for this call and
         * sent again on every retry. Makes the call safe to retry.
         *
         * @param name the header name
         * @param value the caller's value, or null
         * @return this
         */
        public Builder idempotencyKey(String name, String value) {
            if (value != null) {
                headers.put(name, value);
            } else {
                autoIdempotencyHeader = name;
            }
            idempotent = true;
            hasIdempotencyKey = true;
            return this;
        }

        /**
         * A header that falls back to a client setting (for example Corra-Organisation).
         *
         * @param name the header
         * @param value the caller's value, or null
         * @param setting the client setting's key
         * @return this
         */
        public Builder defaultedHeader(String name, Object value, String setting) {
            if (value != null) {
                headers.put(name, format(value));
            } else {
                defaultedHeaders.put(name, setting);
            }
            return this;
        }

        /**
         * @param body an object serialised as JSON
         * @return this
         */
        public Builder jsonBody(Object body) {
            this.jsonBody = body;
            return this;
        }

        /**
         * @param body raw bytes
         * @return this
         */
        public Builder rawBody(RequestBody body) {
            if (body == null) {
                throw new CorraClientException(operationName + ": a request body is required.");
            }
            this.rawBody = body;
            return this;
        }

        /**
         * @param v whether a retry cannot repeat a side effect ({@code x-corra-idempotent: true}); an
         *     idempotency key or an idempotent method keeps the call idempotent either way
         * @return this
         */
        public Builder idempotent(boolean v) {
            this.idempotent = v || hasIdempotencyKey || method.equals("GET") || method.equals("PUT")
                    || method.equals("DELETE") || method.equals("HEAD");
            return this;
        }

        /**
         * @param v whether the operation is planned (x-corra-availability: planned)
         * @return this
         */
        public Builder planned(boolean v) {
            this.planned = v;
            return this;
        }

        /**
         * @param v the Accept header
         * @return this
         */
        public Builder accept(String v) {
            this.accept = v;
            return this;
        }

        /** @return the call */
        public HttpCall build() {
            return new HttpCall(this);
        }
    }
}
