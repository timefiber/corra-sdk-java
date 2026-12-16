package co.timefiber.corra.mcp;

import java.net.URI;
import java.util.List;

/**
 * The Warehouse MCP endpoint's discovered OAuth metadata.
 *
 * @param resource the MCP endpoint: the RFC 8707 {@code resource} and the token audience
 * @param issuer the authorization server's issuer: the client assertion's {@code aud}
 * @param tokenEndpoint where tokens are requested
 * @param scopesSupported the scopes the authorization server offers
 * @param tokenEndpointAuthMethodsSupported {@code private_key_jwt}, and {@code self_signed_tls_client_auth} where mTLS is offered
 * @param tokenEndpointAuthSigningAlgValuesSupported the assertion algorithms accepted
 * @param mutualTlsOffered whether tokens can be bound to a client certificate
 */
public record WarehouseMcpEndpoint(URI resource, String issuer, URI tokenEndpoint, List<String> scopesSupported,
        List<String> tokenEndpointAuthMethodsSupported, List<String> tokenEndpointAuthSigningAlgValuesSupported,
        boolean mutualTlsOffered) {
}
