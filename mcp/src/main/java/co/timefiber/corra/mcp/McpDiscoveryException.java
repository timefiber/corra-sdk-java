package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;

/**
 * An MCP server's OAuth metadata (RFC 9728 protected-resource metadata, RFC 8414 authorization-server metadata)
 * could not be read or does not fit the endpoint: no usable answer, not JSON, or a {@code resource} or {@code issuer}
 * that does not match. Named {@code McpDiscoveryError} in the Corra SDK for Python.
 */
public class McpDiscoveryException extends CorraClientException {
    private static final long serialVersionUID = 1L;

    /** @param message what went wrong */
    public McpDiscoveryException(String message) {
        super(message);
    }

    /**
     * @param message what went wrong
     * @param cause the cause
     * @param retryable whether a later attempt may succeed (a network failure)
     */
    public McpDiscoveryException(String message, Throwable cause, boolean retryable) {
        super(message, cause, retryable);
    }
}
