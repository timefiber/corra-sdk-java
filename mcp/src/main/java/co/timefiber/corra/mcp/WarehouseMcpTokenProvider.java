package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.CorraLog;
import co.timefiber.corra.core.internal.Headers;
import co.timefiber.corra.core.internal.Json;
import co.timefiber.corra.core.internal.SdkVersion;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * OAuth client credentials for one Warehouse MCP workload: discovers the token endpoint, signs a fresh
 * {@code private_key_jwt} assertion (or presents the client certificate) for each token request, and caches the
 * access token until its remaining lifetime drops below min(60 s, half its lifetime). One token request at a time
 * (single-flight); {@link #invalidate(String)} drops a token the endpoint refused ({@code 401}) so the next call asks
 * for a new one. Thread-safe. Tokens and assertions are never logged.
 */
public final class WarehouseMcpTokenProvider {
    private static final CorraLog LOG = CorraLog.get("co.timefiber.corra.mcp");
    private static final String ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    private final WarehouseMcpConfiguration config;
    private final ClientAssertionSigner signer;
    private final HttpClient http;
    private final Clock clock;
    private final Object lock = new Object();
    private WarehouseMcpEndpoint endpoint;
    private String token;
    private Instant refreshAt;
    private int tokenRequests;

    /** @param config the workload's endpoint and credential */
    public WarehouseMcpTokenProvider(WarehouseMcpConfiguration config) {
        this(config, httpClient(config), Clock.systemUTC());
    }

    WarehouseMcpTokenProvider(WarehouseMcpConfiguration config, HttpClient http, Clock clock) {
        this.config = config;
        this.signer = config.signer();
        this.http = http;
        this.clock = clock;
    }

    /** @return the configuration */
    public WarehouseMcpConfiguration configuration() {
        return config;
    }

    /** @return the HTTP client used for discovery and tokens (it carries the client certificate for mTLS) */
    public HttpClient httpClient() {
        return http;
    }

    /** @return the discovered OAuth metadata (discovered on first use, then kept) */
    public WarehouseMcpEndpoint endpoint() {
        synchronized (lock) {
            if (endpoint == null) {
                endpoint = McpDiscovery.warehouse(config.endpoint(), http, config.connectTimeout().plus(config.readTimeout()),
                        config.usesMutualTls());
                LOG.debug("Warehouse MCP {}: issuer {}, token endpoint {}", endpoint.resource(), endpoint.issuer(), endpoint.tokenEndpoint());
            }
            return endpoint;
        }
    }

    /**
     * @return a current access token: the cached one, or a new one
     * @throws co.timefiber.corra.core.exception.CorraServiceException if the token endpoint refuses (see
     *     {@link co.timefiber.corra.mcp.exception})
     */
    public String token() {
        synchronized (lock) {
            if (token != null && clock.instant().isBefore(refreshAt)) {
                return token;
            }
            WarehouseMcpEndpoint ep = endpoint();
            fetch(ep);
            return token;
        }
    }

    /**
     * Drops a token the MCP endpoint refused, so the next {@link #token()} asks for a new one. A token that is no
     * longer the cached one (another thread already renewed it) is ignored.
     *
     * @param refused the refused token, or null to drop whatever is cached
     */
    public void invalidate(String refused) {
        synchronized (lock) {
            if (refused == null || refused.equals(token)) {
                token = null;
                refreshAt = null;
            }
        }
    }

    /** @return how many token requests were made (for tests and diagnostics) */
    public int tokenRequests() {
        synchronized (lock) {
            return tokenRequests;
        }
    }

    private void fetch(WarehouseMcpEndpoint ep) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "client_credentials");
        if (signer != null) {
            form.put("client_assertion_type", ASSERTION_TYPE);
            form.put("client_assertion", signer.sign(config.clientId(), ep.issuer()));
        } else {
            form.put("client_id", config.clientId());
        }
        form.put("resource", config.endpoint().toString());
        if (config.scope() != null) {
            form.put("scope", config.scope());
        }
        StringJoiner body = new StringJoiner("&");
        form.forEach((k, v) -> body.add(enc(k) + "=" + enc(v)));
        HttpRequest req = HttpRequest.newBuilder(ep.tokenEndpoint()).timeout(config.readTimeout())
                .header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
                .header("User-Agent", SdkVersion.userAgent("mcp", null))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        HttpResponse<byte[]> res;
        tokenRequests++;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new CorraClientException("Cannot reach the Warehouse MCP token endpoint " + ep.tokenEndpoint() + ": " + e, e, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CorraClientException("Interrupted while fetching a Warehouse MCP token", e);
        }
        String requestId = Headers.requestId(res.headers().map());
        if (res.statusCode() != 200) {
            throw WarehouseMcpErrors.tokenError(res.statusCode(), res.body(), requestId, Headers.retryAfter(res.headers().map()));
        }
        JsonNode n;
        try {
            n = Json.mapper().readTree(res.body());
        } catch (IOException e) {
            throw new CorraClientException("The Warehouse MCP token endpoint's answer is not JSON (request id " + requestId + ").", e);
        }
        String t = n == null ? null : n.path("access_token").asText(null);
        if (t == null || t.isEmpty()) {
            throw new CorraClientException("The Warehouse MCP token endpoint answered without an access_token (request id " + requestId + ").");
        }
        long expiresIn = Math.max(1, n.path("expires_in").asLong(600));
        long margin = Math.min(60, expiresIn / 2);
        token = t;
        refreshAt = clock.instant().plusSeconds(expiresIn - margin);
        LOG.debug("Warehouse MCP token for {} issued, scope {}, expires in {} s", config.clientId(), n.path("scope").asText(""), expiresIn);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /**
     * @param config the configuration
     * @return an HTTP client with the configured timeouts, extra CA bundle and (mTLS) client certificate; it never
     *     follows redirects
     */
    public static HttpClient httpClient(WarehouseMcpConfiguration config) {
        HttpClient.Builder b = HttpClient.newBuilder().connectTimeout(config.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1);
        if (config.caBundle() != null || config.clientCertificateFile() != null) {
            b.sslContext(sslContext(config.caBundle(), config.clientCertificateFile(), config.clientCertificateKeyFile()));
        }
        return b.build();
    }

    static SSLContext sslContext(Path caBundle, Path certificate, Path key) {
        try {
            TrustManager[] trust = null;
            if (caBundle != null) {
                KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
                ks.load(null, null);
                TrustManagerFactory def = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                def.init((KeyStore) null);
                int i = 0;
                for (TrustManager tm : def.getTrustManagers()) {
                    if (tm instanceof X509TrustManager) {
                        for (X509Certificate c : ((X509TrustManager) tm).getAcceptedIssuers()) {
                            ks.setCertificateEntry("jvm-" + i++, c);
                        }
                    }
                }
                for (Certificate c : certificates(caBundle)) {
                    ks.setCertificateEntry("bundle-" + i++, c);
                }
                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init(ks);
                trust = tmf.getTrustManagers();
            }
            javax.net.ssl.KeyManager[] keys = null;
            if (certificate != null) {
                List<Certificate> chain = new ArrayList<>(certificates(certificate));
                PrivateKey pk = ClientAssertionSigner.parse(new String(Files.readAllBytes(key), StandardCharsets.US_ASCII));
                KeyStore ks = KeyStore.getInstance("PKCS12");
                ks.load(null, null);
                char[] pw = new char[0];
                ks.setKeyEntry("client", pk, pw, chain.toArray(new Certificate[0]));
                KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                kmf.init(ks, pw);
                keys = kmf.getKeyManagers();
            }
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(keys, trust, null);
            return ctx;
        } catch (IOException e) {
            throw new CorraClientException("Cannot read a certificate or key file: " + e.getMessage(), e);
        } catch (GeneralSecurityException e) {
            throw new CorraClientException("Cannot use the certificate or key: " + e.getMessage(), e);
        }
    }

    private static Collection<? extends Certificate> certificates(Path file) throws IOException, GeneralSecurityException {
        try (InputStream in = Files.newInputStream(file)) {
            Collection<? extends Certificate> c = CertificateFactory.getInstance("X.509").generateCertificates(in);
            if (c.isEmpty()) {
                throw new CorraClientException("No PEM certificate in " + file);
            }
            return c;
        }
    }

    /** @return the endpoint URL this provider issues tokens for */
    public URI resource() {
        return config.endpoint();
    }
}
