package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code temporarily_unavailable}: the endpoint is draining, drained or paused; wait for {@link #retryAfter()}.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code TemporarilyUnavailableError} there).
 */
public class TemporarilyUnavailableException extends ServiceUnavailableException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public TemporarilyUnavailableException(CorraServiceException.Builder b) {
        super(b);
    }
}
