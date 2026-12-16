package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.FieldError;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads a refusal in any of the shapes Corra products answer:
 * <ul>
 *   <li>{@code {"error": {"code", "message", "details", "correlation_id"}}} (Data Warehouse, Intelligence);</li>
 *   <li>RFC 9457 problem details with {@code code}, {@code detail}, {@code request_id}, {@code errors[]},
 *       {@code retryable}, {@code retry_after_seconds}, {@code required_permission} (DBaaS);</li>
 *   <li>{@code {"error": "Rate limit exceeded ..."}} (a throttle in front of an API);</li>
 *   <li>{@code {"detail": [...]}} (request validation, code {@code REQUEST_VALIDATION_FAILED}, details
 *       {@code {"errors": [...]}});</li>
 *   <li>anything else (code null; handle by status).</li>
 * </ul>
 */
public final class ErrorParser {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<Map<String, Object>>() { };

    private ErrorParser() {
    }

    /**
     * @param status the HTTP status
     * @param body the body (may be empty)
     * @param requestIdHeader the request id header, or null
     * @param retryAfterHeader the Retry-After header, or null
     * @return a builder with code, message, details, request id and retry-after filled in
     */
    public static CorraServiceException.Builder parse(int status, byte[] body, String requestIdHeader, Duration retryAfterHeader) {
        CorraServiceException.Builder b = CorraServiceException.builder().statusCode(status).requestId(requestIdHeader)
                .retryAfter(retryAfterHeader);
        JsonNode n = null;
        try {
            if (body != null && body.length > 0) {
                n = Json.mapper().readTree(body);
            }
        } catch (Exception e) {
            n = null;
        }
        Integer retryAfterSeconds = null;
        if (n != null && n.isObject()) {
            JsonNode err = n.get("error");
            if (err != null && err.isObject()) {
                b.errorCode(text(err, "code")).errorMessage(text(err, "message"));
                JsonNode d = err.get("details");
                if (d != null && d.isObject()) {
                    b.details(Json.mapper().convertValue(d, MAP));
                    if (d.hasNonNull("retry_after_seconds")) {
                        retryAfterSeconds = d.get("retry_after_seconds").asInt();
                    }
                }
                if (requestIdHeader == null) {
                    b.requestId(text(err, "correlation_id"));
                }
            } else if (err != null && err.isTextual()) {
                b.errorCode(status == 429 ? "RATE_LIMITED" : null).errorMessage(err.asText());
            } else if (n.has("code") && n.get("code").isTextual()) {
                b.errorCode(n.get("code").asText());
                String msg = text(n, "detail");
                b.errorMessage(msg != null ? msg : text(n, "title"));
                ObjectNode details = ((ObjectNode) n).deepCopy();
                details.remove("code");
                details.remove("detail");
                b.details(Json.mapper().convertValue(details, MAP));
                if (requestIdHeader == null) {
                    b.requestId(text(n, "request_id"));
                }
                if (n.hasNonNull("retry_after_seconds") && n.get("retry_after_seconds").canConvertToInt()) {
                    retryAfterSeconds = n.get("retry_after_seconds").asInt();
                }
                if (n.hasNonNull("retryable") && n.get("retryable").isBoolean()) {
                    b.problemRetryable(n.get("retryable").asBoolean());
                }
                if (n.hasNonNull("required_permission")) {
                    b.requiredPermission(n.get("required_permission").asText());
                }
                b.errors(fieldErrors(n.get("errors")));
            } else if (n.has("detail")) {
                JsonNode d = n.get("detail");
                Map<String, Object> details = new LinkedHashMap<>();
                if (d.isArray()) {
                    // FastAPI request validation (Corra Intelligence): the same code in every Corra SDK.
                    b.errorCode("REQUEST_VALIDATION_FAILED");
                    b.errorMessage("The request does not match the operation's parameters or body.");
                    details.put("errors", Json.mapper().convertValue(d, Object.class));
                } else {
                    b.errorMessage(d.isTextual() ? d.asText() : String.valueOf(d));
                    details.put("detail", Json.mapper().convertValue(d, Object.class));
                }
                b.details(details);
            }
        }
        if (b.errorCode() == null && (n == null || !n.isObject())) {
            String text = body == null ? "" : new String(body, StandardCharsets.UTF_8).trim();
            if (text.length() > 200) {
                text = text.substring(0, 200) + "...";
            }
            b.errorMessage("HTTP " + status + (text.isEmpty() || text.startsWith("<") ? "" : ": " + Redactor.redact(text)));
        }
        if (retryAfterSeconds != null && retryAfterSeconds >= 0) {
            b.retryAfterSeconds(retryAfterSeconds);
            if (retryAfterHeader == null) {
                b.retryAfter(Duration.ofSeconds(retryAfterSeconds));
            }
        }
        return b;
    }

    private static List<FieldError> fieldErrors(JsonNode arr) {
        List<FieldError> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode e : arr) {
                if (e.isObject()) {
                    out.add(new FieldError(text(e, "pointer"), text(e, "code"), text(e, "message")));
                }
            }
        }
        return out;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
