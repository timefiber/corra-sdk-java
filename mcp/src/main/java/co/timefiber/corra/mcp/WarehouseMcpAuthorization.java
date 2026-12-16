package co.timefiber.corra.mcp;

import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.HttpRequestSnapshot;
import io.modelcontextprotocol.client.transport.customizer.McpHttpClientTransportAuthorizationErrorHandler;
import io.modelcontextprotocol.client.transport.customizer.McpAsyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.common.McpTransportContext;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Plugs Warehouse MCP client credentials into the MCP Java SDK's {@link HttpClientStreamableHttpTransport}: as its
 * request customizer it adds {@code Authorization: Bearer <token>} to every request (a cached token, or a new one);
 * as its authorization-error handler it drops a token the endpoint answered {@code 401} for and has the transport
 * replay the request once with a new token. A {@code 403} is not retried.
 *
 * <pre>{@code
 * WarehouseMcpAuthorization auth = WarehouseMcpAuthorization.create(WarehouseMcpConfiguration.fromEnvironment());
 * McpSyncClient client = McpClient.sync(auth.transport().build()).build();
 * }</pre>
 */
public final class WarehouseMcpAuthorization implements McpAsyncHttpClientRequestCustomizer,
        McpHttpClientTransportAuthorizationErrorHandler {
    private static final String BEARER = "Bearer ";
    private final WarehouseMcpTokenProvider tokens;

    private WarehouseMcpAuthorization(WarehouseMcpTokenProvider tokens) {
        this.tokens = tokens;
    }

    /**
     * @param config the workload's endpoint and credential
     * @return the authorization for that workload
     */
    public static WarehouseMcpAuthorization create(WarehouseMcpConfiguration config) {
        return new WarehouseMcpAuthorization(new WarehouseMcpTokenProvider(config));
    }

    /**
     * @param tokens a token provider (to share its cache)
     * @return the authorization using it
     */
    public static WarehouseMcpAuthorization create(WarehouseMcpTokenProvider tokens) {
        return new WarehouseMcpAuthorization(tokens);
    }

    /** @return the token provider */
    public WarehouseMcpTokenProvider tokenProvider() {
        return tokens;
    }

    /**
     * A transport builder for the workload's endpoint with this authorization and the provider's HTTP settings (CA
     * bundle, client certificate, connect timeout) already set. Add your own settings, then {@code build()}.
     *
     * @return the transport builder
     */
    public HttpClientStreamableHttpTransport.Builder transport() {
        URI endpoint = tokens.resource();
        WarehouseMcpConfiguration c = tokens.configuration();
        java.net.http.HttpClient.Builder http = java.net.http.HttpClient.newBuilder().connectTimeout(c.connectTimeout())
                .followRedirects(java.net.http.HttpClient.Redirect.NEVER).version(java.net.http.HttpClient.Version.HTTP_1_1);
        if (c.caBundle() != null || c.clientCertificateFile() != null) {
            http.sslContext(tokens.httpClient().sslContext());
        }
        String path = endpoint.getRawPath() == null || endpoint.getRawPath().isEmpty() ? "/" : endpoint.getRawPath();
        return HttpClientStreamableHttpTransport.builder(McpDiscovery.origin(endpoint)).endpoint(path).clientBuilder(http)
                .connectTimeout(c.connectTimeout()).addAsyncHttpRequestCustomizer(this).authorizationErrorHandler(this);
    }

    @Override
    public Publisher<HttpRequest.Builder> customize(HttpRequest.Builder builder, String method, URI endpoint, String body,
            McpTransportContext context) {
        // A token request may block (discovery, the token endpoint): never on a non-blocking thread.
        return Mono.fromCallable(() -> builder.setHeader("Authorization", BEARER + tokens.token()))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Publisher<Boolean> handle(HttpRequestSnapshot request, HttpResponse.ResponseInfo response, McpTransportContext context) {
        if (response.statusCode() != 401) {
            return Mono.just(false);
        }
        return Mono.fromCallable(() -> {
            String sent = request.headers().firstValue("Authorization").orElse(null);
            tokens.invalidate(sent != null && sent.startsWith(BEARER) ? sent.substring(BEARER.length()) : null);
            return true;
        }).subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public int maxRetries() {
        return 1;
    }
}
