package co.timefiber.corra.mcp;

import java.net.URI;
import java.util.List;

/**
 * A Corra Capabilities MCP server's discovered OAuth metadata: what an MCP host's own authorization-code + PKCE
 * flow needs (public client, scope {@code corra.capabilities}, the person consents in Corra Data Warehouse and signs in to
 * Corra).
 *
 * @param resource the server URL: the RFC 8707 {@code resource} to ask for
 * @param issuer the authorization server's issuer (also returned as {@code iss} with the code, RFC 9207)
 * @param authorizationEndpoint where the person's browser is sent
 * @param tokenEndpoint where the code and refresh tokens are exchanged
 * @param registrationEndpoint dynamic registration (needs an initial access token from Timefiber), or null
 * @param revocationEndpoint token revocation (RFC 7009), or null
 * @param scopesSupported the scopes offered ({@code corra.capabilities})
 * @param codeChallengeMethodsSupported the PKCE methods ({@code S256})
 */
public record CapabilitiesMcpEndpoint(URI resource, String issuer, URI authorizationEndpoint, URI tokenEndpoint,
        URI registrationEndpoint, URI revocationEndpoint, List<String> scopesSupported, List<String> codeChallengeMethodsSupported) {
}
