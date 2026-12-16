package co.timefiber.corra.mcp.exception;

import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.CorraServiceException;

/**
 * The Warehouse MCP token endpoint answered {@code invalid_request}: the token request is malformed (a repeated parameter, a wrong assertion type).
 *
 * <p>Named by the rule shared with the Corra SDKs for Python and .NET ({@code InvalidRequestError} there).
 */
public class InvalidRequestException extends ValidationException {
    private static final long serialVersionUID = 1L;

    /** @param b the exception's values */
    public InvalidRequestException(CorraServiceException.Builder b) {
        super(b);
    }
}
