package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code unsupported_grant_type}: only {@code client_credentials} is supported.
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code UnsupportedGrantTypeError} there).
 */
public class UnsupportedGrantTypeException extends ValidationException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public UnsupportedGrantTypeException(CorraServiceException.Builder b) {
        super(b);
    }
}
