package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.TokenExchangeException;
import co.timefiber.corra.core.internal.CorraLog;
import co.timefiber.corra.core.internal.Headers;
import co.timefiber.corra.core.internal.Json;
import co.timefiber.corra.core.internal.Redactor;
import co.timefiber.corra.core.internal.Sleeper;
import co.timefiber.corra.core.retry.RetryPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

/**
 * Exchanges a Corra account access key for a bearer token for one product (OAuth 2.0 client
 * credentials, RFC 6749 §4.4, with the RFC 8707 {@code resource} of the product), and caches it.
 *
 * <p>A cached token is reused until fewer than 60 seconds of it are left; then (or after the
 * product answered 401) one thread fetches a new one while the others wait for it. The secret
 * access key is sent only to the token endpoint, with HTTP Basic authentication
 * ({@code client_secret_basic}); it is never logged. Every Corra client creates its own provider;
 * you need this class only to call a Corra API without the SDK's clients.
 */
public final class ClientCredentialsTokenProvider {
    private static final CorraLog LOG = CorraLog.get("co.timefiber.corra.auth");

    private final CorraCredentialsProvider credentialsProvider;
    private final URI tokenEndpoint;
    private final String resource;
    private final String scope;
    private final HttpClient http;
    private final RetryPolicy retryPolicy;
    private final Duration refreshBefore;
    private final Duration attemptTimeout;
    private final String userAgent;
    private final Clock clock;
    private final Sleeper sleeper;

    private final Object lock = new Object();
    private volatile CachedToken cached;

    private ClientCredentialsTokenProvider(Builder b) {
        this.credentialsProvider = Objects.requireNonNull(b.credentialsProvider, "credentialsProvider");
        this.tokenEndpoint = Objects.requireNonNull(b.tokenEndpoint, "tokenEndpoint");
        this.resource = Objects.requireNonNull(b.resource, "resource");
        this.scope = b.scope;
        this.http = b.httpClient != null ? b.httpClient
                : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
        this.retryPolicy = b.retryPolicy == null ? RetryPolicy.defaultPolicy() : b.retryPolicy;
        this.refreshBefore = b.refreshBefore;
        this.attemptTimeout = b.attemptTimeout;
        this.userAgent = b.userAgent;
        this.clock = b.clock;
        this.sleeper = b.sleeper;
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /** @return the product resource, for example {@code urn:corra:api:datawarehouse} */
    public String resource() {
        return resource;
    }

    /** @return the token endpoint */
    public URI tokenEndpoint() {
        return tokenEndpoint;
    }

    /**
     * @return a token with at least the refresh margin (60 s) left, fetching one if needed
     * @throws TokenExchangeException if the token endpoint refused the key
     * @throws CorraClientException if there are no credentials or the endpoint could not be reached
     */
    public String resolveToken() {
        CachedToken c = cached;
        if (c != null && c.usable(clock.instant(), refreshBefore)) {
            return c.token;
        }
        synchronized (lock) {
            c = cached;
            if (c != null && c.usable(clock.instant(), refreshBefore)) {
                return c.token;
            }
            cached = fetch();
            return cached.token;
        }
    }

    /**
     * Fetches a new token unless another thread already replaced {@code rejected}. Called after a
     * product answered 401 with the {@code rejected} token.
     *
     * @param rejected the token the product refused
     * @return a fresh token
     */
    public String refreshAfterRejection(String rejected) {
        synchronized (lock) {
            CachedToken c = cached;
            if (c != null && !c.token.equals(rejected) && c.usable(clock.instant(), refreshBefore)) {
                return c.token;
            }
            cached = fetch();
            return cached.token;
        }
    }

    /** Forgets the cached token. */
    public void invalidate() {
        synchronized (lock) {
            cached = null;
        }
    }

    private CachedToken fetch() {
        CorraCredentials creds = credentialsProvider.resolveCredentials();
        String form = "grant_type=client_credentials&resource=" + enc(resource) + (scope == null ? "" : "&scope=" + enc(scope));
        String basic = Base64.getEncoder().encodeToString((enc(creds.accessKeyId()) + ":" + enc(creds.secretAccessKey()))
                .getBytes(StandardCharsets.UTF_8));
        int attempt = 0;
        while (true) {
            attempt++;
            HttpRequest.Builder rb = HttpRequest.newBuilder(tokenEndpoint)
                    .timeout(attemptTimeout)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Accept", "application/json")
                    .header("Authorization", "Basic " + basic)
                    .POST(HttpRequest.BodyPublishers.ofString(form));
            if (userAgent != null) {
                rb.header("User-Agent", userAgent);
            }
            long start = System.nanoTime();
            HttpResponse<byte[]> res;
            try {
                res = http.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
            } catch (IOException e) {
                LOG.debug("Token request to {} failed (attempt {}): {}", tokenEndpoint, attempt, e.toString());
                if (attempt >= retryPolicy.maxAttempts()) {
                    throw new CorraClientException("Cannot reach the Corra account token endpoint " + tokenEndpoint
                            + " after " + attempt + " attempts: " + Redactor.redact(e.toString(), creds.secretAccessKey()), e, true);
                }
                sleeper.sleep(retryPolicy.delayBeforeRetry(attempt - 1, null));
                continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CorraClientException("Interrupted while fetching a token", e);
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            String requestId = Headers.requestId(res.headers().map());
            if (res.statusCode() == 200) {
                try {
                    JsonNode n = Json.mapper().readTree(res.body());
                    String token = n.path("access_token").asText(null);
                    long expiresIn = n.path("expires_in").asLong(900);
                    if (token == null || token.isEmpty()) {
                        throw new CorraClientException("The token endpoint answered without an access_token (request id " + requestId + ").");
                    }
                    LOG.debug("Token for {} issued to {} in {} ms, expires in {} s", resource, creds.accessKeyId(), ms, expiresIn);
                    return new CachedToken(token, clock.instant().plusSeconds(expiresIn));
                } catch (IOException e) {
                    throw new CorraClientException("The token endpoint's answer is not JSON (request id " + requestId + ").", e);
                }
            }
            TokenExchangeException ex = refusal(res, requestId);
            LOG.debug("Token request for {} refused: {} {} (attempt {}, {} ms, request id {})", resource, res.statusCode(), ex.errorCode(), attempt, ms, requestId);
            if (ex.retryable() && attempt < retryPolicy.maxAttempts()) {
                sleeper.sleep(retryPolicy.delayBeforeRetry(attempt - 1, ex.retryAfter()));
                continue;
            }
            throw ex;
        }
    }

    private TokenExchangeException refusal(HttpResponse<byte[]> res, String requestId) {
        String code = null;
        String message = null;
        try {
            JsonNode n = Json.mapper().readTree(res.body());
            JsonNode err = n.path("error");
            if (err.isTextual()) {
                code = err.asText();
                message = n.path("error_description").asText(null);
            } else if (err.isObject()) {
                code = err.path("code").asText(null);
                message = err.path("message").asText(null);
            }
        } catch (IOException | RuntimeException e) {
            // not JSON: keep the status
        }
        if (message == null) {
            message = "The Corra account token endpoint refused the access key";
        }
        if ("invalid_client".equals(code)) {
            message += ". Check the access key ID and secret, and that the key is active and not expired.";
        } else if ("invalid_target".equals(code)) {
            message += ". The access key holds no role in this product (" + resource + "): add one in Corra home.";
        }
        CorraServiceException.Builder b = CorraServiceException.builder()
                .serviceName("Corra account")
                .statusCode(res.statusCode())
                .errorCode(code)
                .errorMessage(Redactor.redact(message))
                .requestId(requestId)
                .retryAfter(Headers.retryAfter(res.headers().map()));
        return new TokenExchangeException(b);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static final class CachedToken {
        final String token;
        final Instant expiresAt;

        CachedToken(String token, Instant expiresAt) {
            this.token = token;
            this.expiresAt = expiresAt;
        }

        boolean usable(Instant now, Duration margin) {
            return now.plus(margin).isBefore(expiresAt);
        }
    }

    /** Builds a {@link ClientCredentialsTokenProvider}. */
    public static final class Builder {
        private CorraCredentialsProvider credentialsProvider;
        private URI tokenEndpoint;
        private String resource;
        private String scope;
        private HttpClient httpClient;
        private RetryPolicy retryPolicy;
        private Duration refreshBefore = Duration.ofSeconds(60);
        private Duration attemptTimeout = Duration.ofSeconds(30);
        private String userAgent;
        private Clock clock = Clock.systemUTC();
        private Sleeper sleeper = Sleeper.SYSTEM;

        private Builder() {
        }

        /**
         * @param v the access key source
         * @return this
         */
        public Builder credentialsProvider(CorraCredentialsProvider v) { this.credentialsProvider = v; return this; }
        /**
         * @param v the cell's token endpoint, {@code https://{cell}-id.corra.timefiber.co/oauth2/token}
         * @return this
         */
        public Builder tokenEndpoint(URI v) { this.tokenEndpoint = v; return this; }
        /**
         * @param v the product resource, for example {@code urn:corra:api:datawarehouse}
         * @return this
         */
        public Builder resource(String v) { this.resource = v; return this; }
        /**
         * @param v an optional space-separated scope (default: everything the key holds)
         * @return this
         */
        public Builder scope(String v) { this.scope = v; return this; }
        /**
         * @param v the HTTP client
         * @return this
         */
        public Builder httpClient(HttpClient v) { this.httpClient = v; return this; }
        /**
         * @param v the retry policy for token requests
         * @return this
         */
        public Builder retryPolicy(RetryPolicy v) { this.retryPolicy = v; return this; }
        /**
         * @param v renew when less than this is left (default 60 s)
         * @return this
         */
        public Builder refreshBefore(Duration v) { this.refreshBefore = Objects.requireNonNull(v); return this; }
        /**
         * @param v the timeout of one token request
         * @return this
         */
        public Builder attemptTimeout(Duration v) { this.attemptTimeout = Objects.requireNonNull(v); return this; }
        /**
         * @param v the user agent
         * @return this
         */
        public Builder userAgent(String v) { this.userAgent = v; return this; }
        /**
         * @param v the clock (tests)
         * @return this
         */
        public Builder clock(Clock v) { this.clock = Objects.requireNonNull(v); return this; }
        /**
         * @param v how to wait between attempts (tests)
         * @return this
         */
        public Builder sleeper(Sleeper v) { this.sleeper = Objects.requireNonNull(v); return this; }

        /** @return the provider */
        public ClientCredentialsTokenProvider build() {
            return new ClientCredentialsTokenProvider(this);
        }
    }
}
