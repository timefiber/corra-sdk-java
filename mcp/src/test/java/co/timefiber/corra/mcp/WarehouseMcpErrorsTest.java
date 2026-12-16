package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.AuthenticationException;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ResourceNotFoundException;
import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.ThrottlingException;
import co.timefiber.corra.core.exception.ValidationException;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WarehouseMcpErrorsTest {
    static McpSchema.CallToolResult result(boolean error, Map<String, Object> doc) {
        return McpSchema.CallToolResult.builder(List.of(new McpSchema.TextContent(null, "text", null))).isError(error).structuredContent(doc)
                .build();
    }

    static Map<String, Object> failed(String code) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("failed", true);
        d.put("code", code);
        d.put("message", "Message for " + code);
        return d;
    }

    @Test
    void successIsNotAnError() {
        assertNull(WarehouseMcpErrors.toolError("list_datasets", result(false, Map.of("tool", "list_datasets"))));
    }

    @Test
    void deniedIsAccessDeniedWithTheDecision() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("denied", true);
        d.put("reason", "dimension_restricted");
        d.put("reason_label", "Restricted dimension outside workload scope");
        d.put("policy", "warehouse.query.dimension.restricted");
        d.put("deny_event_id", "dny_1");
        d.put("missing_scope", Map.of("kind", "dimension", "id", "ds_0123456789abcdef.branch", "name", "branch"));
        CorraServiceException e = WarehouseMcpErrors.toolError("query_metric", result(true, d));
        assertInstanceOf(AccessDeniedException.class, e);
        assertEquals("dimension_restricted", e.errorCode());
        assertEquals("dny_1", e.details().get("deny_event_id"));
        assertTrue(e.errorMessage().contains("Restricted dimension outside workload scope"));
        assertTrue(e.serviceName().contains("query_metric"));
    }

    @Test
    void theDailyBudgetIsThrottling() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("denied", true);
        d.put("reason", "budget_reached");
        d.put("budget_resets_at", "2026-12-16T23:00:00Z");
        CorraServiceException e = WarehouseMcpErrors.toolError("query_metric", result(true, d));
        assertInstanceOf(ThrottlingException.class, e);
        assertEquals("2026-12-16T23:00:00Z", e.details().get("budget_resets_at"));
    }

    @Test
    void failuresByKind() {
        for (String c : new String[] {"PRINCIPAL_NOT_READY", "DOWNSTREAM_UNAVAILABLE", "CUT_OFF", "ENDPOINT_NOT_SERVING"}) {
            assertInstanceOf(ServiceUnavailableException.class, WarehouseMcpErrors.toolError("t", result(true, failed(c))), c);
        }
        assertInstanceOf(ResourceNotFoundException.class, WarehouseMcpErrors.toolError("t", result(true, failed("NOT_FOUND"))));
        for (String c : new String[] {"VALIDATION_FAILED", "SQL_REJECTED"}) {
            assertInstanceOf(ValidationException.class, WarehouseMcpErrors.toolError("t", result(true, failed(c))), c);
        }
        for (String c : new String[] {"QUERY_DENIED", "TOOL_NOT_GRANTED", "INSUFFICIENT_SCOPE"}) {
            assertInstanceOf(AccessDeniedException.class, WarehouseMcpErrors.toolError("t", result(true, failed(c))), c);
        }
        for (String c : new String[] {"WORKLOAD_NOT_ACTIVE", "WORKLOAD_EXPIRED", "WORKLOAD_REVOKED", "WORKLOAD_NOT_FOUND"}) {
            assertInstanceOf(AuthenticationException.class, WarehouseMcpErrors.toolError("t", result(true, failed(c))), c);
        }
        CorraServiceException unknown = WarehouseMcpErrors.toolError("t", result(true, failed("SOMETHING_NEW")));
        assertEquals(CorraServiceException.class, unknown.getClass());
        assertEquals("SOMETHING_NEW", unknown.errorCode());
        assertEquals("Message for SOMETHING_NEW", unknown.errorMessage());
    }

    @Test
    void aSchemaRefusalIsInvalidArguments() {
        McpSchema.CallToolResult r = McpSchema.CallToolResult.builder(List.of(new McpSchema.TextContent(null,
                "Error executing tool query_metric: 1 validation error for query_metricArguments", null))).isError(true).build();
        CorraServiceException e = WarehouseMcpErrors.toolError("query_metric", r);
        assertInstanceOf(ValidationException.class, e);
        assertEquals("INVALID_ARGUMENTS", e.errorCode());
        assertTrue(e.errorMessage().contains("validation error"));
    }

    @Test
    void mapsProtocolAndTransportErrors() {
        McpError unknown = new McpError(new McpSchema.JSONRPCResponse.JSONRPCError(-32602, "Unknown resource: warehouse://metrics/x", null));
        RuntimeException e = WarehouseMcpErrors.map("warehouse://metrics/x", new RuntimeException(unknown));
        assertInstanceOf(ResourceNotFoundException.class, e);
        assertInstanceOf(ServiceUnavailableException.class,
                WarehouseMcpErrors.map("x", new RuntimeException("Received unexpected status code: 503")));
        CorraClientException mine = new CorraClientException("mine");
        assertSame(mine, WarehouseMcpErrors.map("x", new RuntimeException(new RuntimeException(mine))));
        assertInstanceOf(CorraClientException.class, WarehouseMcpErrors.map("x", new RuntimeException("connection reset")));
    }
}
