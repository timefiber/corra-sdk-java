package co.timefiber.corra.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.ConflictException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.FieldError;
import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.ValidationException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ErrorParserTest {
    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void corraEnvelope() {
        CorraServiceException e = ErrorParser.parse(403, b("{\"error\":{\"code\":\"FOLDER_NOT_PERMITTED\",\"message\":\"no\","
                + "\"details\":{\"folder\":\"x\"},\"correlation_id\":\"req-1\"}}"), null, null).build();
        assertEquals("FOLDER_NOT_PERMITTED", e.errorCode());
        assertEquals("x", e.details().get("folder"));
        assertEquals("req-1", e.requestId());
    }

    @Test
    void problemDetails() {
        CorraServiceException e = ErrorParser.parse(429, b("{\"type\":\"urn:corra:dbaas:problem:rate_limited\",\"title\":\"Too many\","
                + "\"status\":429,\"code\":\"rate_limited\",\"detail\":\"slow down\",\"request_id\":\"r-9\",\"retry_after_seconds\":7}"),
                null, null).build();
        assertEquals("rate_limited", e.errorCode());
        assertEquals("slow down", e.errorMessage());
        assertEquals("r-9", e.requestId());
        assertEquals(Duration.ofSeconds(7), e.retryAfter());
    }

    @Test
    void throttleString() {
        CorraServiceException e = ErrorParser.parse(429, b("{\"error\":\"Rate limit exceeded: 100 per 1 minute\"}"), "h-1", null).build();
        assertEquals("RATE_LIMITED", e.errorCode());
        assertEquals("h-1", e.requestId());
    }

    @Test
    void requestValidation() {
        CorraServiceException e = ErrorParser.parse(422, b("{\"detail\":[{\"loc\":[\"body\",\"x\"],\"msg\":\"bad\",\"type\":\"t\"}]}"),
                null, null).build();
        // Deliberately changed (sdkregen BRIEF: one code in every Corra SDK): was VALIDATION_ERROR, a real Intelligence code.
        assertEquals("REQUEST_VALIDATION_FAILED", e.errorCode());
        assertTrue(e instanceof ValidationException);
        assertEquals(1, ((java.util.List<?>) e.details().get("errors")).size());
    }

    @Test
    void problemFieldsAndCategory() {
        CorraServiceException e = ErrorParser.parse(400, b("{\"type\":\"urn:corra:dbaas:problem:validation_failed\",\"title\":\"Invalid\","
                + "\"status\":400,\"code\":\"validation_failed\",\"detail\":\"bad\",\"request_id\":\"r-1\",\"retryable\":false,"
                + "\"errors\":[{\"pointer\":\"/name\",\"code\":\"required\",\"message\":\"name is required\"}]}"), null, null).build();
        assertTrue(e instanceof ValidationException);
        assertEquals(1, e.errors().size());
        assertEquals(new FieldError("/name", "required", "name is required"), e.errors().get(0));
        assertFalse(e.retryable());
        assertNull(e.retryAfterSeconds());

        CorraServiceException d = ErrorParser.parse(403, b("{\"type\":\"t\",\"title\":\"No\",\"status\":403,\"code\":\"permission_denied\","
                + "\"request_id\":\"r-2\",\"required_permission\":\"database.read\"}"), null, null).build();
        assertTrue(d instanceof AccessDeniedException);
        assertEquals("database.read", d.requiredPermission());

        CorraServiceException u = ErrorParser.parse(503, b("{\"type\":\"t\",\"title\":\"Busy\",\"status\":503,\"code\":\"unavailable\","
                + "\"request_id\":\"r-3\",\"retryable\":true,\"retry_after_seconds\":4}"), null, null).build();
        assertTrue(u instanceof ServiceUnavailableException);
        assertTrue(u.retryable());
        assertEquals(Integer.valueOf(4), u.retryAfterSeconds());
        assertEquals(Duration.ofSeconds(4), u.retryAfter());
    }

    @Test
    void malformedProblemFieldsAreTolerated() {
        CorraServiceException e = ErrorParser.parse(409, b("{\"code\":\"conflict\",\"title\":\"x\",\"errors\":\"nope\","
                + "\"retryable\":\"yes\",\"retry_after_seconds\":\"soon\"}"), null, null).build();
        assertTrue(e instanceof ConflictException);
        assertTrue(e.errors().isEmpty());
        assertNull(e.retryAfterSeconds());
        assertFalse(e.retryable());
    }

    @Test
    void htmlGateway() {
        CorraServiceException e = ErrorParser.parse(502, b("<html>bad gateway</html>"), null, null).build();
        assertNull(e.errorCode());
        assertEquals("HTTP 502", e.errorMessage());
    }
}
