package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.AuthenticationException;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ResourceNotFoundException;
import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.ThrottlingException;
import co.timefiber.corra.core.exception.TokenExchangeException;
import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.internal.Json;
import co.timefiber.corra.core.internal.Redactor;
import co.timefiber.corra.mcp.exception.InvalidClientException;
import co.timefiber.corra.mcp.exception.InvalidRequestException;
import co.timefiber.corra.mcp.exception.InvalidScopeException;
import co.timefiber.corra.mcp.exception.InvalidTargetException;
import co.timefiber.corra.mcp.exception.TemporarilyUnavailableException;
import co.timefiber.corra.mcp.exception.UnauthorizedClientException;
import co.timefiber.corra.mcp.exception.UnsupportedGrantTypeException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps Warehouse MCP refusals to the Corra SDK's exception families, the same way in the Corra SDKs for Python and
 * .NET:
 *
 * <ul>
 * <li>Token endpoint errors (RFC 6749) by {@code error}: {@code invalid_client} → {@link InvalidClientException}
 * (authentication), {@code invalid_target}, {@code invalid_request}, {@code invalid_scope},
 * {@code unsupported_grant_type} → validation, {@code unauthorized_client} → access denied (the workload has not
 * passed its bounded test), {@code temporarily_unavailable} → service unavailable (with {@code Retry-After}).</li>
 * <li>A tool result with {@code isError}: {@code denied} → the {@code reason} as the error code,
 * {@link ThrottlingException} for {@code budget_reached}, otherwise {@link AccessDeniedException};
 * {@code failed} → the {@code code}, by kind (see {@link #toolError}); a result without structured content (the
 * arguments did not match the tool's schema) → {@code INVALID_ARGUMENTS}, {@link ValidationException}.</li>
 * </ul>
 *
 * <p>The {@link CorraServiceException#serviceName()} is "Corra Warehouse MCP"; {@link CorraServiceException#details()}
 * holds the rest of the refusal ({@code reason_label}, {@code policy}, {@code deny_event_id}, {@code missing_scope},
 * {@code budget_resets_at}, {@code call_id}).
 */
public final class WarehouseMcpErrors {
    /** The service name on every Warehouse MCP exception. */
    public static final String SERVICE = "Corra Warehouse MCP";

    private static final Set<String> UNAVAILABLE = set("PRINCIPAL_NOT_READY", "DOWNSTREAM_UNAVAILABLE", "CUT_OFF", "ENDPOINT_NOT_SERVING");
    private static final Set<String> INVALID = set("VALIDATION_FAILED", "SQL_REJECTED", "INVALID_ARGUMENTS");
    private static final Set<String> DENIED = set("QUERY_DENIED", "TOOL_NOT_GRANTED", "INSUFFICIENT_SCOPE");
    private static final Set<String> UNAUTHENTICATED = set("WORKLOAD_NOT_ACTIVE", "WORKLOAD_EXPIRED", "WORKLOAD_REVOKED",
            "WORKLOAD_NOT_FOUND");
    private static final Pattern STATUS = Pattern.compile("status code:? ?(\\d{3})");

    private WarehouseMcpErrors() {
    }

    private static Set<String> set(String... v) {
        return new HashSet<>(Arrays.asList(v));
    }

    /**
     * @param status the token endpoint's HTTP status
     * @param body its answer
     * @param requestId its request id, or null
     * @param retryAfter its Retry-After, or null
     * @return the exception for the refusal
     */
    public static CorraServiceException tokenError(int status, byte[] body, String requestId, Duration retryAfter) {
        String code = null;
        String description = null;
        try {
            JsonNode n = Json.mapper().readTree(body);
            if (n != null && n.path("error").isTextual()) {
                code = n.path("error").asText();
                description = n.path("error_description").asText(null);
            }
        } catch (IOException | RuntimeException e) {
            // not JSON: keep the status
        }
        CorraServiceException.Builder b = new CorraServiceException.Builder().serviceName(SERVICE + " token endpoint").statusCode(status)
                .errorCode(code).requestId(requestId).retryAfter(retryAfter)
                .errorMessage(Redactor.redact(description != null ? description : "The Warehouse MCP token endpoint refused the request"));
        Function<CorraServiceException.Builder, CorraServiceException> c = code == null ? null : tokenClass(code);
        if (c != null) {
            return c.apply(b);
        }
        CorraServiceException category = b.build();
        return category.getClass() == CorraServiceException.class ? new TokenExchangeException(b) : category;
    }

    private static Function<CorraServiceException.Builder, CorraServiceException> tokenClass(String code) {
        switch (code) {
            case "invalid_client":
                return InvalidClientException::new;
            case "invalid_target":
                return InvalidTargetException::new;
            case "invalid_request":
                return InvalidRequestException::new;
            case "invalid_scope":
                return InvalidScopeException::new;
            case "unsupported_grant_type":
                return UnsupportedGrantTypeException::new;
            case "unauthorized_client":
                return UnauthorizedClientException::new;
            case "temporarily_unavailable":
                return TemporarilyUnavailableException::new;
            default:
                return null;
        }
    }

    /**
     * @param tool the tool that was called
     * @param result its result
     * @return the exception for a result with {@code isError}, or null when the call succeeded
     */
    public static CorraServiceException toolError(String tool, McpSchema.CallToolResult result) {
        if (result == null || !Boolean.TRUE.equals(result.isError())) {
            return null;
        }
        Map<String, Object> doc = document(result.structuredContent());
        CorraServiceException.Builder b = new CorraServiceException.Builder().serviceName(SERVICE + " (" + tool + ")");
        if (doc != null && Boolean.TRUE.equals(doc.get("denied"))) {
            String reason = String.valueOf(doc.get("reason"));
            boolean budget = "budget_reached".equals(reason);
            b.statusCode(budget ? 429 : 403).errorCode(reason).details(doc)
                    .errorMessage("Refused: " + doc.getOrDefault("reason_label", reason) + " (policy " + doc.get("policy")
                            + ", deny event " + doc.get("deny_event_id") + ")");
            return budget ? new ThrottlingException(b) : new AccessDeniedException(b);
        }
        if (doc != null && Boolean.TRUE.equals(doc.get("failed"))) {
            String code = String.valueOf(doc.get("code"));
            b.errorCode(code).details(doc).errorMessage(String.valueOf(doc.getOrDefault("message", code)));
            if (UNAVAILABLE.contains(code)) {
                return new ServiceUnavailableException(b.statusCode(503));
            } else if ("NOT_FOUND".equals(code)) {
                return new ResourceNotFoundException(b.statusCode(404));
            } else if (INVALID.contains(code)) {
                return new ValidationException(b.statusCode(400));
            } else if (DENIED.contains(code)) {
                return new AccessDeniedException(b.statusCode(403));
            } else if (UNAUTHENTICATED.contains(code)) {
                return new AuthenticationException(b.statusCode(401));
            }
            // An unknown code: the base service exception (the call itself was answered 200).
            return b.statusCode(200).build();
        }
        String text = text(result);
        return new ValidationException(b.statusCode(400).errorCode("INVALID_ARGUMENTS")
                .errorMessage(text.isEmpty() ? "The arguments do not match the tool's input schema." : text));
    }

    /**
     * Maps what the MCP SDK threw (a transport status, a JSON-RPC error) to the SDK's families; a
     * {@link CorraException} found among the causes (for example a token refusal) is returned as it is.
     *
     * @param operation the tool, resource or prompt, for messages
     * @param error what was thrown
     * @return the exception to throw
     */
    public static RuntimeException map(String operation, Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof CorraException) {
                return (CorraException) t;
            }
        }
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof McpHttpClientTransportAuthorizationException) {
                int status = ((McpHttpClientTransportAuthorizationException) t).getResponseInfo().statusCode();
                CorraServiceException.Builder b = new CorraServiceException.Builder().serviceName(SERVICE).statusCode(status)
                        .errorCode(status == 401 ? "invalid_token" : "insufficient_scope").cause(error)
                        .errorMessage(status == 401 ? "The Warehouse MCP refused the access token (the workload may be revoked or expired)."
                                : "The Warehouse MCP refused the request (an Origin not allowed, or a token without warehouse:metrics).");
                return b.build();
            }
            if (t instanceof McpError) {
                McpSchema.JSONRPCResponse.JSONRPCError e = ((McpError) t).getJsonRpcError();
                int code = e == null || e.code() == null ? 0 : e.code();
                String message = e == null ? String.valueOf(t.getMessage()) : e.message();
                int status = code == -32602 ? (message != null && message.startsWith("Unknown") ? 404 : 400)
                        : code == -32600 ? 403 : code == -32000 ? 503 : code == -32603 ? 503 : 400;
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("jsonrpc_code", code);
                if (e != null && e.data() != null) {
                    details.put("data", e.data());
                }
                return new CorraServiceException.Builder().serviceName(SERVICE + " (" + operation + ")").statusCode(status)
                        .errorCode(String.valueOf(code)).errorMessage(message).details(details).cause(error).build();
            }
        }
        String message = String.valueOf(error.getMessage());
        Matcher m = STATUS.matcher(message);
        if (m.find()) {
            int status = Integer.parseInt(m.group(1));
            return new CorraServiceException.Builder().serviceName(SERVICE).statusCode(status).cause(error)
                    .errorMessage(status == 503 ? "The Warehouse MCP isn't accepting calls right now (draining, drained or paused): "
                            + "call again later." : message).build();
        }
        return new CorraClientException("The Warehouse MCP call " + operation + " failed: " + message, error, true);
    }

    static Map<String, Object> document(Object structured) {
        if (structured == null) {
            return null;
        }
        return Json.mapper().convertValue(structured, new TypeReference<LinkedHashMap<String, Object>>() { });
    }

    static String text(McpSchema.CallToolResult result) {
        StringBuilder s = new StringBuilder();
        if (result.content() != null) {
            for (McpSchema.Content c : result.content()) {
                if (c instanceof McpSchema.TextContent) {
                    s.append(s.length() == 0 ? "" : "\n").append(((McpSchema.TextContent) c).text());
                }
            }
        }
        return s.toString();
    }
}
