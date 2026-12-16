package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.Deprecation;
import co.timefiber.corra.core.auth.ClientCredentialsTokenProvider;
import co.timefiber.corra.core.client.ClientOverrideConfiguration;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.OperationNotAvailableException;
import co.timefiber.corra.core.retry.RetryPolicy;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends a generated client's calls: endpoint, token, user agent, idempotency keys, retries with
 * back-off and jitter, one token refresh after a 401, refusals mapped to typed exceptions, a DEBUG
 * log line per attempt (never a secret).
 */
public final class ClientRuntime implements AutoCloseable {
    private static final CorraLog REQUEST_LOG = CorraLog.get("co.timefiber.corra.request");
    private static final CorraLog DEPRECATION_LOG = CorraLog.get("co.timefiber.corra.deprecation");

    private final ServiceMetadata service;
    private final URI endpoint;
    private final ClientCredentialsTokenProvider tokens;
    private final HttpClient http;
    private final boolean ownsHttp;
    private final ClientOverrideConfiguration config;
    private final Map<String, String> settings;
    private final String userAgent;
    private final Sleeper sleeper;
    private final Set<String> deprecationWarned = ConcurrentHashMap.newKeySet();

    /**
     * @param service the product
     * @param endpoint the API base URI
     * @param tokens the token provider
     * @param http the HTTP client
     * @param ownsHttp whether {@link #close()} closes the HTTP client
     * @param config the override configuration
     * @param settings client settings headers can default to (for example organisationId)
     * @param sleeper how to wait between attempts
     */
    public ClientRuntime(ServiceMetadata service, URI endpoint, ClientCredentialsTokenProvider tokens, HttpClient http,
            boolean ownsHttp, ClientOverrideConfiguration config, Map<String, String> settings, Sleeper sleeper) {
        this.service = service;
        this.endpoint = endpoint;
        this.tokens = tokens;
        this.http = http;
        this.ownsHttp = ownsHttp;
        this.config = config;
        this.settings = settings;
        this.userAgent = SdkVersion.userAgent(service.serviceKey(), config.applicationId());
        this.sleeper = sleeper;
    }

    /** @return the product */
    public ServiceMetadata service() {
        return service;
    }

    /** @return the API base URI */
    public URI endpoint() {
        return endpoint;
    }

    /** @return the configuration */
    public ClientOverrideConfiguration configuration() {
        return config;
    }

    /** @return the user agent */
    public String userAgent() {
        return userAgent;
    }

    /** @return the SDK's JSON mapper */
    public com.fasterxml.jackson.databind.ObjectMapper json() {
        return Json.mapper();
    }

    /** @return the token provider */
    public ClientCredentialsTokenProvider tokenProvider() {
        return tokens;
    }

    /**
     * Sends the call, retrying as the policy allows.
     *
     * @param call the call
     * @return the 2xx answer
     * @throws CorraServiceException the product's refusal (a per-code subclass where known)
     * @throws CorraClientException no usable answer
     */
    public HttpResult execute(HttpCall call) {
        if (call.planned && !config.enablePlannedOperations()) {
            throw new OperationNotAvailableException(service.serviceName(), call.operationName);
        }
        HttpRequest.Builder template = HttpRequest.newBuilder(uri(call));
        byte[] body = body(call);
        String contentType = call.rawBody != null ? call.rawBody.contentType() : call.jsonBody != null ? "application/json" : null;
        for (Map.Entry<String, String> h : config.headers().entrySet()) {
            template.setHeader(h.getKey(), h.getValue());
        }
        template.setHeader("User-Agent", userAgent);
        if (call.accept != null) {
            template.setHeader("Accept", call.accept);
        }
        if (contentType != null) {
            template.setHeader("Content-Type", contentType);
        }
        for (Map.Entry<String, String> h : call.headers.entrySet()) {
            template.setHeader(h.getKey(), h.getValue());
        }
        for (Map.Entry<String, String> h : call.defaultedHeaders.entrySet()) {
            String v = settings.get(h.getValue());
            if (v == null) {
                throw new CorraClientException(call.operationName + ": the " + h.getKey() + " header is required. Set it on the request or "
                        + h.getValue() + "(...) on the client builder.");
            }
            template.setHeader(h.getKey(), v);
        }
        if (call.autoIdempotencyHeader != null) {
            template.setHeader(call.autoIdempotencyHeader, UUID.randomUUID().toString());
        }
        HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body);
        template.method(call.method, publisher);

        RetryPolicy policy = config.retryPolicy();
        long deadline = config.apiCallTimeout() == null ? Long.MAX_VALUE : System.nanoTime() + config.apiCallTimeout().toNanos();
        boolean refreshed = false;
        int attempt = 0;
        RuntimeException last = null;
        while (true) {
            attempt++;
            String token = tokens.resolveToken();
            Duration attemptTimeout = config.apiCallAttemptTimeout();
            if (deadline != Long.MAX_VALUE) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    throw timedOut(call, last);
                }
                attemptTimeout = Duration.ofNanos(Math.min(attemptTimeout.toNanos(), left));
            }
            HttpRequest request = template.copy().timeout(attemptTimeout).setHeader("Authorization", "Bearer " + token).build();
            long start = System.nanoTime();
            HttpResponse<byte[]> res;
            try {
                res = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            } catch (IOException e) {
                long ms = (System.nanoTime() - start) / 1_000_000;
                REQUEST_LOG.debug("{} {} {} failed in {} ms (attempt {}): {}", call.operationName, call.method, call.path, ms, attempt, e.toString());
                // Nothing reached Corra when the connection could not be opened: always safe to retry.
                boolean nothingSent = e instanceof ConnectException || e instanceof java.net.http.HttpConnectTimeoutException;
                last = new CorraClientException(service.serviceName() + " " + call.operationName + ": "
                        + (e instanceof java.net.http.HttpTimeoutException ? "timed out" : "network error") + " after " + attempt
                        + " attempt(s): " + Redactor.redact(e.toString()), e, true);
                if ((call.idempotent || nothingSent) && attempt < policy.maxAttempts()) {
                    if (!sleepOrStop(policy.delayBeforeRetry(attempt - 1, null), deadline)) {
                        throw timedOut(call, last);
                    }
                    continue;
                }
                throw last;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CorraClientException("Interrupted during " + call.operationName, e);
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            String requestId = Headers.requestId(res.headers().map());
            REQUEST_LOG.debug("{} {} {} -> {} in {} ms (attempt {}, request id {})", call.operationName, call.method, call.path,
                    res.statusCode(), ms, attempt, requestId);
            warnIfDeprecated(call, res.headers().map());
            if (res.statusCode() >= 200 && res.statusCode() < 300) {
                return new HttpResult(res.statusCode(), res.headers().map(), res.body());
            }
            CorraServiceException.Builder eb = ErrorParser.parse(res.statusCode(), res.body(), requestId, Headers.retryAfter(res.headers().map()))
                    .serviceName(service.serviceName());
            if (res.statusCode() == 401 && !refreshed) {
                // The token expired or was revoked early: fetch a new one and try again once (not counted as an attempt).
                refreshed = true;
                tokens.refreshAfterRejection(token);
                attempt--;
                continue;
            }
            CorraServiceException ex = service.exceptionFactory().apply(eb);
            last = ex;
            if (retryable(call, res.statusCode(), ex) && attempt < policy.maxAttempts()) {
                if (policy.retryAfterTooLong(ex.retryAfter())) {
                    // Corra asked for a longer wait than the SDK honours: hand the refusal to the caller now.
                    throw ex;
                }
                if (!sleepOrStop(policy.delayBeforeRetry(attempt - 1, ex.retryAfter()), deadline)) {
                    throw ex;
                }
                continue;
            }
            throw ex;
        }
    }

    /**
     * Whether a refusal may be retried: 429 and 503 always; 500, 502 and 504 only for an idempotent call; a 409
     * saying the same idempotency key is still in use only when the call carries one (it is resent unchanged).
     */
    static boolean retryable(HttpCall call, int status, CorraServiceException ex) {
        if (status == 429 || status == 503) {
            return true;
        }
        if (status == 500 || status == 502 || status == 504) {
            return call.idempotent;
        }
        if (status == 409 && call.hasIdempotencyKey) {
            String code = ex.errorCode();
            return "IDEMPOTENCY_KEY_IN_USE".equals(code) || "idempotency_request_in_progress".equals(code);
        }
        return false;
    }

    private void warnIfDeprecated(HttpCall call, Map<String, java.util.List<String>> headers) {
        Deprecation d = Deprecation.parse(headers).orElse(null);
        if (d == null || !deprecationWarned.add(call.operationName)) {
            return;
        }
        DEPRECATION_LOG.warn(deprecationMessage(service.serviceName(), call.operationName, d));
    }

    /**
     * @param serviceName the product's name
     * @param operation the operation
     * @param d the notice
     * @return the warning text: "&lt;Product&gt; &lt;Operation&gt;: Corra marks this call deprecated (sunset &lt;date&gt;); see &lt;link&gt;"
     */
    public static String deprecationMessage(String serviceName, String operation, Deprecation d) {
        StringBuilder m = new StringBuilder(serviceName).append(' ').append(operation).append(": Corra marks this call deprecated");
        if (d.sunset() != null) {
            m.append(" (sunset ").append(d.sunset()).append(')');
        }
        if (d.link() != null) {
            m.append("; see ").append(d.link());
        }
        return m.toString();
    }

    private boolean sleepOrStop(Duration delay, long deadline) {
        if (deadline != Long.MAX_VALUE && System.nanoTime() + delay.toNanos() >= deadline) {
            return false;
        }
        sleeper.sleep(delay);
        return true;
    }

    private CorraClientException timedOut(HttpCall call, RuntimeException last) {
        return new CorraClientException(service.serviceName() + " " + call.operationName + " did not complete within the API call timeout ("
                + config.apiCallTimeout() + ")", last, true);
    }

    private URI uri(HttpCall call) {
        String base = endpoint.toString();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String q = call.queryString();
        return URI.create(base + call.path + (q.isEmpty() ? "" : "?" + q));
    }

    private byte[] body(HttpCall call) {
        if (call.rawBody != null) {
            return call.rawBody.unsafeBytes();
        }
        if (call.jsonBody == null) {
            return null;
        }
        try {
            return Json.mapper().writeValueAsBytes(call.jsonBody);
        } catch (JsonProcessingException e) {
            throw new CorraClientException(call.operationName + ": cannot write the request as JSON: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * @param result the answer
     * @param type the response type
     * @param <T> the type
     * @return the body read as the type
     */
    public <T> T read(HttpResult result, Class<T> type) {
        return read(result, Json.mapper().getTypeFactory().constructType(type));
    }

    /**
     * @param result the answer
     * @param type the response type
     * @param <T> the type
     * @return the body read as the type
     */
    public <T> T read(HttpResult result, JavaType type) {
        try {
            return Json.mapper().readValue(result.body(), type);
        } catch (IOException e) {
            throw new CorraClientException(service.serviceName() + ": cannot read the answer (request id " + result.metadata().requestId()
                    + "): " + Redactor.redact(e.getMessage()), e);
        }
    }

    /**
     * @param result the answer
     * @return the body as UTF-8 text
     */
    public String readText(HttpResult result) {
        return new String(result.body(), StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        if (ownsHttp && http instanceof AutoCloseable) {
            try {
                ((AutoCloseable) http).close();
            } catch (Exception e) {
                // closing is best effort
            }
        }
    }
}
