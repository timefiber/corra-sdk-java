package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.CorraClientException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class McpDiscoveryTest {
    static final Duration T = Duration.ofSeconds(5);
    FakeWarehouseMcp fake;
    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws Exception {
        fake = new FakeWarehouseMcp("EdDSA");
    }

    @AfterEach
    void stop() {
        fake.close();
    }

    @Test
    void metadataUrlsUsePathInsertion() {
        assertEquals("https://warehouse-mcp.example.com/.well-known/oauth-protected-resource/mcp",
                McpDiscovery.protectedResourceMetadataUrl(URI.create("https://warehouse-mcp.example.com/mcp")).toString());
        assertEquals("https://cap.example.com/.well-known/oauth-protected-resource/mcp/w/ws_1",
                McpDiscovery.protectedResourceMetadataUrl(URI.create("https://cap.example.com/mcp/w/ws_1/")).toString());
        assertEquals("https://as.example.com/.well-known/oauth-authorization-server",
                McpDiscovery.authorizationServerMetadataUrl("https://as.example.com").toString());
        assertEquals("https://as.example.com/.well-known/oauth-authorization-server/tenant",
                McpDiscovery.authorizationServerMetadataUrl("https://as.example.com/tenant").toString());
        assertEquals("https://warehouse-mcp.example.com/mcp", McpDiscovery.canonical(URI.create("HTTPS://Warehouse-MCP.example.com:443/mcp/")));
    }

    @Test
    void discoversTheWarehouseTokenEndpoint() {
        WarehouseMcpEndpoint ep = McpDiscovery.warehouse(fake.endpoint(), http, T, false);
        assertEquals(fake.base, ep.issuer());
        assertEquals(URI.create(fake.base + "/oauth/token"), ep.tokenEndpoint());
        assertEquals(List.of("warehouse:metrics", "warehouse:sql"), ep.scopesSupported());
        assertTrue(ep.tokenEndpointAuthMethodsSupported().contains("private_key_jwt"));
        assertFalse(ep.mutualTlsOffered());
    }

    @Test
    void refusesMetadataForAnotherResource() {
        fake.prmResource = "https://elsewhere.example.com/mcp";
        McpDiscoveryException e = assertThrows(McpDiscoveryException.class, () -> McpDiscovery.warehouse(fake.endpoint(), http, T, false));
        assertTrue(e.getMessage().contains("elsewhere.example.com"));
    }

    @Test
    void refusesAnIssuerMismatch() {
        fake.asIssuer = "https://attacker.example.com";
        McpDiscoveryException e = assertThrows(McpDiscoveryException.class, () -> McpDiscovery.warehouse(fake.endpoint(), http, T, false));
        assertTrue(e.getMessage().contains("refusing to send credentials"));
    }

    @Test
    void refusesWhatIsNotAnMcpEndpoint() {
        McpDiscoveryException e = assertThrows(McpDiscoveryException.class,
                () -> McpDiscovery.warehouse(URI.create(fake.base + "/other"), http, T, false));
        assertTrue(e.getMessage().contains("404"));
        assertTrue(e instanceof CorraClientException);
    }

    @Test
    void capabilitiesHelpers() throws Exception {
        assertEquals("https://cap.example.com/mcp", CapabilitiesMcp.serverUrl(URI.create("https://cap.example.com/")).toString());
        assertEquals("https://cap.example.com/mcp/w/ws_01-A", CapabilitiesMcp.serverUrl(URI.create("https://cap.example.com"), "ws_01-A").toString());
        assertThrows(CorraClientException.class, () -> CapabilitiesMcp.serverUrl(URI.create("https://cap.example.com"), "-bad"));
        assertThrows(CorraClientException.class, () -> CapabilitiesMcp.serverUrl(URI.create("https://cap.example.com"), "a/b"));

        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + s.getAddress().getPort();
        s.createContext("/.well-known/oauth-protected-resource/mcp/w/ws_1", x -> json(x, "{\"resource\":\"" + base
                + "/mcp/w/ws_1\",\"authorization_servers\":[\"" + base + "\"],\"scopes_supported\":[\"corra.capabilities\"]}"));
        s.createContext("/.well-known/oauth-authorization-server", x -> json(x, "{\"issuer\":\"" + base + "\",\"authorization_endpoint\":\""
                + base + "/oauth/authorize\",\"token_endpoint\":\"" + base + "/oauth/token\",\"registration_endpoint\":\"" + base
                + "/oauth/register\",\"revocation_endpoint\":\"" + base + "/oauth/revoke\",\"scopes_supported\":[\"corra.capabilities\"],"
                + "\"code_challenge_methods_supported\":[\"S256\"],\"grant_types_supported\":[\"authorization_code\",\"refresh_token\"]}"));
        s.start();
        try {
            CapabilitiesMcpEndpoint ep = CapabilitiesMcp.discover(URI.create(base + "/mcp/w/ws_1"));
            assertEquals(URI.create(base + "/oauth/authorize"), ep.authorizationEndpoint());
            assertEquals(URI.create(base + "/oauth/revoke"), ep.revocationEndpoint());
            assertEquals(List.of("S256"), ep.codeChallengeMethodsSupported());
            assertEquals(List.of("corra.capabilities"), ep.scopesSupported());
            // The Warehouse MCP's client credentials are refused for a server without client_credentials.
            assertThrows(McpDiscoveryException.class, () -> McpDiscovery.warehouse(URI.create(base + "/mcp/w/ws_1"), http, T, false));
        } finally {
            s.stop(0);
        }
    }

    private static void json(com.sun.net.httpserver.HttpExchange x, String body) throws java.io.IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(200, b.length);
        x.getResponseBody().write(b);
        x.close();
    }
}
