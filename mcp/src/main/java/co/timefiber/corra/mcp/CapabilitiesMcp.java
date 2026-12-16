package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.ClientSettings;
import co.timefiber.corra.core.internal.SystemSettings;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Helpers for the Corra Capabilities MCP, which lets an approved assistant use Corra AS A PERSON, inside one
 * workspace, with that person's consent.
 *
 * <p>There is deliberately no headless sign-in: the person reviews the request in Corra Data Warehouse and signs in to
 * Corra on Corra's own pages (OAuth 2.1 authorization code with PKCE S256, public clients only). An MCP host does
 * that flow with its own OAuth client (the official MCP SDKs have one); these helpers give it the server URLs and the
 * discovered metadata. See the Capabilities MCP integrator reference.
 */
public final class CapabilitiesMcp {
    private static final Pattern WORKSPACE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

    private CapabilitiesMcp() {
    }

    /**
     * @param origin the Capabilities MCP origin, {@code https://<origin>}
     * @return the server URL where the person picks the workspace on the consent page: {@code <origin>/mcp}
     */
    public static URI serverUrl(URI origin) {
        return URI.create(McpDiscovery.origin(McpDiscovery.checkedUrl(origin.toString(), "Capabilities MCP origin")) + "/mcp");
    }

    /**
     * @param origin the Capabilities MCP origin, {@code https://<origin>}
     * @param workspaceId a Corra workspace ID
     * @return the workspace's own server URL, {@code <origin>/mcp/w/<workspace_id>} (one workspace per connection)
     */
    public static URI serverUrl(URI origin, String workspaceId) {
        if (workspaceId == null || !WORKSPACE_ID.matcher(workspaceId).matches()) {
            throw new CorraClientException("Not a Corra workspace ID: " + workspaceId + " (letters, digits, '_' and '-', 1-64).");
        }
        return URI.create(serverUrl(origin) + "/w/" + workspaceId);
    }

    /**
     * @return the server URL from {@code CORRA_MCP_CAPABILITIES_URL} or {@code mcp_capabilities_url}, or null
     */
    public static URI serverUrlFromEnvironment() {
        return serverUrlFromEnvironment(SystemSettings.system());
    }

    /**
     * @param system where the environment and profile are read
     * @return the configured server URL, or null
     */
    public static URI serverUrlFromEnvironment(SystemSettings system) {
        String v = new ClientSettings(system, "mcp").get("corra.mcpCapabilitiesUrl", new String[] {WarehouseMcpConfiguration.ENV_CAPABILITIES_URL},
                "mcp_capabilities_url");
        return v == null ? null : McpDiscovery.checkedUrl(v, "Capabilities MCP server URL");
    }

    /**
     * @param serverUrl a Capabilities MCP server URL
     * @return its OAuth metadata (authorization, token, registration and revocation endpoints)
     */
    public static CapabilitiesMcpEndpoint discover(URI serverUrl) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
        return McpDiscovery.capabilities(serverUrl, http, Duration.ofSeconds(10));
    }
}
