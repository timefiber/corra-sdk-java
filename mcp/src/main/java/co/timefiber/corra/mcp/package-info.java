/**
 * Corra MCP add-on (artifact {@code corra-mcp}, Java 17+): connect agents to Corra's MCP servers with the official
 * MCP Java SDK.
 *
 * <ul>
 * <li><b>Corra Warehouse MCP</b> (your organisation's own workloads): {@link co.timefiber.corra.mcp.CorraWarehouseMcp}
 * is a typed client per tool; {@link co.timefiber.corra.mcp.WarehouseMcpAuthorization} plugs OAuth client credentials
 * ({@code private_key_jwt} or mTLS) with discovery, a token cache and refresh into the SDK's
 * {@code HttpClientStreamableHttpTransport}; {@link co.timefiber.corra.mcp.WarehouseMcpTools} names every tool,
 * resource and prompt (generated from the server's catalogue).</li>
 * <li><b>Corra Capabilities MCP</b> (an assistant acting as a person, with that person's consent): there is no
 * headless sign-in; {@link co.timefiber.corra.mcp.CapabilitiesMcp} gives the server URLs and the OAuth metadata an
 * MCP host's own authorization-code + PKCE flow needs.</li>
 * </ul>
 */
package co.timefiber.corra.mcp;
