package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code unauthorized_client}: the workload has not passed its bounded test in Corra Data Warehouse yet.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code UnauthorizedClientError} there).
 */
public class UnauthorizedClientException extends AccessDeniedException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public UnauthorizedClientException(CorraServiceException.Builder b) {
        super(b);
    }
}
