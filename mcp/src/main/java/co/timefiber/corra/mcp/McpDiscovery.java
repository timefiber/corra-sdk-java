package co.timefiber.corra.mcp;

import co.timefiber.corra.core.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * OAuth discovery for Corra's MCP servers: the protected-resource metadata of the MCP endpoint (RFC 9728, path
 * insertion: {@code /mcp} is described at {@code /.well-known/oauth-protected-resource/mcp}), then the
 * authorization-server metadata of the server it names (RFC 8414). Every answer is checked against the endpoint:
 * the {@code resource} must be the endpoint URL and the {@code issuer} the authorization server named.
 */
public final class McpDiscovery {
    private McpDiscovery() {
    }

    /**
     * Discovers the Warehouse MCP's token endpoint.
     *
     * @param endpoint the MCP endpoint (the workload's Audience)
     * @param http the HTTP client (with the workload's client certificate for mTLS)
     * @param timeout each request's timeout
     * @param mutualTls whether the workload authenticates with its client certificate
     * @return the endpoint's OAuth metadata
     * @throws McpDiscoveryException if the metadata cannot be read or does not fit
     */
    public static WarehouseMcpEndpoint warehouse(URI endpoint, HttpClient http, Duration timeout, boolean mutualTls) {
        String issuer = authorizationServerOf(endpoint, http, timeout);
        JsonNode as = authorizationServer(issuer, http, timeout);
        List<String> grants = strings(as.path("grant_types_supported"));
        if (!as.path("grant_types_supported").isMissingNode() && !grants.contains("client_credentials")) {
            throw new McpDiscoveryException("The authorization server " + issuer + " does not offer client_credentials (it offers "
                    + grants + "): is " + endpoint + " the Warehouse MCP?");
        }
        List<String> methods = strings(as.path("token_endpoint_auth_methods_supported"));
        String method = mutualTls ? "self_signed_tls_client_auth" : "private_key_jwt";
        if (!as.path("token_endpoint_auth_methods_supported").isMissingNode() && !methods.contains(method)) {
            throw new McpDiscoveryException("The authorization server " + issuer + " does not accept " + method + " (it accepts "
                    + methods + ")" + (mutualTls ? ": this endpoint is not deployed with client certificates; use a private key." : "."));
        }
        return new WarehouseMcpEndpoint(endpoint, issuer, URI.create(as.path("token_endpoint").asText()),
                strings(as.path("scopes_supported")), methods, strings(as.path("token_endpoint_auth_signing_alg_values_supported")),
                as.path("tls_client_certificate_bound_access_tokens").asBoolean(false));
    }

    /**
     * Discovers a Capabilities MCP server's authorization server (for an MCP host's own authorization-code + PKCE flow).
     *
     * @param serverUrl the server URL, {@code https://<origin>/mcp} or {@code https://<origin>/mcp/w/<workspace_id>}
     * @param http the HTTP client
     * @param timeout each request's timeout
     * @return the server's OAuth metadata
     * @throws McpDiscoveryException if the metadata cannot be read or does not fit
     */
    public static CapabilitiesMcpEndpoint capabilities(URI serverUrl, HttpClient http, Duration timeout) {
        String issuer = authorizationServerOf(serverUrl, http, timeout);
        JsonNode as = authorizationServer(issuer, http, timeout);
        return new CapabilitiesMcpEndpoint(serverUrl, issuer, uri(as, "authorization_endpoint"), URI.create(as.path("token_endpoint").asText()),
                uri(as, "registration_endpoint"), uri(as, "revocation_endpoint"), strings(as.path("scopes_supported")),
                strings(as.path("code_challenge_methods_supported")));
    }

    /**
     * @param resource an MCP endpoint
     * @return where its protected-resource metadata is (RFC 9728 path insertion)
     */
    public static URI protectedResourceMetadataUrl(URI resource) {
        String path = resource.getRawPath() == null ? "" : resource.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return URI.create(origin(resource) + "/.well-known/oauth-protected-resource" + path);
    }

    /**
     * @param issuer an authorization server's issuer
     * @return where its metadata is (RFC 8414 path insertion)
     */
    public static URI authorizationServerMetadataUrl(String issuer) {
        URI u = URI.create(issuer);
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return URI.create(origin(u) + "/.well-known/oauth-authorization-server" + path);
    }

    /**
     * The form endpoints are compared in: lower-case scheme and host, the port when it is not the default, the path
     * without a trailing slash.
     *
     * @param u a URL
     * @return its canonical form
     */
    public static String canonical(URI u) {
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return origin(u) + path;
    }

    static String origin(URI u) {
        String scheme = u.getScheme().toLowerCase(Locale.ROOT);
        int port = u.getPort();
        boolean dflt = port < 0 || ("https".equals(scheme) && port == 443) || ("http".equals(scheme) && port == 80);
        return scheme + "://" + u.getHost().toLowerCase(Locale.ROOT) + (dflt ? "" : ":" + port);
    }

    static URI checkedUrl(String url, String what) {
        URI u;
        try {
            u = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new McpDiscoveryException("The " + what + " is not a URL: " + url, e, false);
        }
        if (u.getScheme() == null || u.getHost() == null
                || !("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))) {
            throw new McpDiscoveryException("The " + what + " must be an absolute https URL, not " + url);
        }
        if (u.getRawQuery() != null || u.getRawFragment() != null) {
            throw new McpDiscoveryException("The " + what + " must not have a query or fragment: " + url);
        }
        return u;
    }

    private static String authorizationServerOf(URI endpoint, HttpClient http, Duration timeout) {
        URI prmUrl = protectedResourceMetadataUrl(endpoint);
        JsonNode prm = getJson(prmUrl, http, timeout);
        String resource = prm.path("resource").asText(null);
        if (resource == null || !canonical(URI.create(resource)).equals(canonical(endpoint))) {
            throw new McpDiscoveryException("The protected-resource metadata at " + prmUrl + " describes " + resource + ", not "
                    + endpoint + ": check the endpoint URL (the workload's Audience).");
        }
        JsonNode servers = prm.path("authorization_servers");
        if (!servers.isArray() || servers.size() == 0 || !servers.get(0).isTextual()) {
            throw new McpDiscoveryException("The protected-resource metadata at " + prmUrl + " names no authorization server.");
        }
        return servers.get(0).asText();
    }

    private static JsonNode authorizationServer(String issuer, HttpClient http, Duration timeout) {
        URI asUrl = authorizationServerMetadataUrl(issuer);
        JsonNode as = getJson(asUrl, http, timeout);
        String declared = as.path("issuer").asText(null);
        if (declared == null || !strip(declared).equals(strip(issuer))) {
            throw new McpDiscoveryException("The authorization-server metadata at " + asUrl + " is for issuer " + declared + ", not "
                    + issuer + " (RFC 8414 §3.3): refusing to send credentials there.");
        }
        if (!as.path("token_endpoint").isTextual()) {
            throw new McpDiscoveryException("The authorization-server metadata at " + asUrl + " has no token_endpoint.");
        }
        return as;
    }

    private static JsonNode getJson(URI url, HttpClient http, Duration timeout) {
        HttpResponse<byte[]> res;
        try {
            res = http.send(HttpRequest.newBuilder(url).timeout(timeout).header("Accept", "application/json").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new McpDiscoveryException("Cannot read " + url + ": " + e, e, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new McpDiscoveryException("Interrupted while reading " + url, e, false);
        }
        if (res.statusCode() != 200) {
            throw new McpDiscoveryException("Cannot read " + url + ": HTTP " + res.statusCode()
                    + (res.statusCode() == 404 ? " (is this a Corra MCP endpoint?)" : ""), null, res.statusCode() >= 500);
        }
        try {
            JsonNode n = Json.mapper().readTree(res.body());
            if (n == null || !n.isObject()) {
                throw new McpDiscoveryException("The answer from " + url + " is not a JSON object.");
            }
            return n;
        } catch (IOException e) {
            throw new McpDiscoveryException("The answer from " + url + " is not JSON.", e, false);
        }
    }

    private static String strip(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static URI uri(JsonNode n, String field) {
        return n.path(field).isTextual() ? URI.create(n.path(field).asText()) : null;
    }

    private static List<String> strings(JsonNode n) {
        if (!n.isArray()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        n.forEach(x -> out.add(x.asText()));
        return Collections.unmodifiableList(out);
    }
}
