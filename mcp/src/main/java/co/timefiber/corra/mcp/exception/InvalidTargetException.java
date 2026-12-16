package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code invalid_target}: the {@code resource} is missing or is not this endpoint's URL.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code InvalidTargetError} there).
 */
public class InvalidTargetException extends ValidationException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public InvalidTargetException(CorraServiceException.Builder b) {
        super(b);
    }
}
