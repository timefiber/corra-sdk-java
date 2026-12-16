package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code invalid_scope}: the requested scope does not include {@code warehouse:metrics}.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code InvalidScopeError} there).
 */
public class InvalidScopeException extends ValidationException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public InvalidScopeException(CorraServiceException.Builder b) {
        super(b);
    }
}
