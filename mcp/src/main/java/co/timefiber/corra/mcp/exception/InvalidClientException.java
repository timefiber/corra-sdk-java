package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.AuthenticationException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code invalid_client}: the assertion or certificate was refused, the client is unknown, or the workload (or its key or certificate) is revoked or past its expiry date.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code InvalidClientError} there).
 */
public class InvalidClientException extends AuthenticationException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public InvalidClientException(CorraServiceException.Builder b) {
        super(b);
    }
}
