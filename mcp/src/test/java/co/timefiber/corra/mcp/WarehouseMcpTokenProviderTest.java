package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.AuthenticationException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.TokenExchangeException;
import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.mcp.exception.InvalidClientException;
import co.timefiber.corra.mcp.exception.InvalidRequestException;
import co.timefiber.corra.mcp.exception.InvalidScopeException;
import co.timefiber.corra.mcp.exception.InvalidTargetException;
import co.timefiber.corra.mcp.exception.TemporarilyUnavailableException;
import co.timefiber.corra.mcp.exception.UnauthorizedClientException;
import co.timefiber.corra.mcp.exception.UnsupportedGrantTypeException;
import java.net.http.HttpClient;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WarehouseMcpTokenProviderTest {
    FakeWarehouseMcp fake;
    final MutableClock clock = new MutableClock(Instant.now());

    static final class MutableClock extends Clock {
        volatile Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @BeforeEach
    void start() throws Exception {
        fake = new FakeWarehouseMcp("ES256");
    }

    @AfterEach
    void stop() {
        fake.close();
    }

    WarehouseMcpTokenProvider provider(WarehouseMcpConfiguration c) {
        return new WarehouseMcpTokenProvider(c, HttpClient.newHttpClient(), clock);
    }

    @Test
    void discoversSignsAndCachesTheToken() {
        WarehouseMcpTokenProvider p = provider(fake.config().build());
        String t = p.token();
        assertEquals(t, p.token());
        assertEquals(1, fake.tokenCount.get());
        assertEquals(fake.base, p.endpoint().issuer());
        assertEquals(fake.base + "/oauth/token", p.endpoint().tokenEndpoint().toString());
        Map<String, String> form = fake.tokenForms.get(0);
        assertEquals("urn:ietf:params:oauth:client-assertion-type:jwt-bearer", form.get("client_assertion_type"));
        assertEquals(fake.base + "/mcp", form.get("resource"));
        assertFalse(form.containsKey("scope"), "no scope: every scope the workload holds");
    }

    @Test
    void renewsBeforeExpiryWithAFreshAssertion() {
        fake.expiresIn = 600;
        WarehouseMcpTokenProvider p = provider(fake.config().scope("warehouse:metrics").build());
        String first = p.token();
        clock.now = clock.now.plusSeconds(539);
        assertEquals(first, p.token());
        clock.now = clock.now.plusSeconds(1);
        String second = p.token();
        assertNotEquals(first, second);
        assertEquals(2, fake.tokenCount.get());
        assertEquals(2, fake.jtis.size(), "each token request signs a new jti");
        assertEquals("warehouse:metrics", fake.tokenForms.get(1).get("scope"));
    }

    @Test
    void aShortLivedTokenIsRenewedAtHalfItsLife() {
        fake.expiresIn = 60;
        WarehouseMcpTokenProvider p = provider(fake.config().build());
        String first = p.token();
        clock.now = clock.now.plusSeconds(29);
        assertEquals(first, p.token());
        clock.now = clock.now.plusSeconds(1);
        assertNotEquals(first, p.token());
    }

    @Test
    void invalidateDropsOnlyTheRefusedToken() {
        WarehouseMcpTokenProvider p = provider(fake.config().build());
        String first = p.token();
        p.invalidate("an-older-token");
        assertEquals(first, p.token());
        p.invalidate(first);
        assertNotEquals(first, p.token());
        assertEquals(2, p.tokenRequests());
    }

    @Test
    void oneTokenRequestForManyThreads() throws Exception {
        fake.tokenDelayMillis = 200;
        WarehouseMcpTokenProvider p = provider(fake.config().build());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                calls.add(p::token);
            }
            List<String> tokens = new ArrayList<>();
            for (Future<String> f : pool.invokeAll(calls)) {
                tokens.add(f.get());
            }
            assertEquals(1, tokens.stream().distinct().count());
            assertEquals(1, fake.tokenCount.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void mutualTlsSendsTheClientIdAndNoAssertion() {
        WarehouseMcpConfiguration c = WarehouseMcpConfiguration.builder().endpoint(fake.endpoint()).clientId(FakeWarehouseMcp.CLIENT_ID)
                .clientCertificate(Paths.get("/nonexistent/cert.pem"), Paths.get("/nonexistent/key.pem"))
                .systemSettings(co.timefiber.corra.core.internal.SystemSettings.of(Map.of(), Map.of(), Paths.get("/nonexistent"))).build();
        assertTrue(c.usesMutualTls());
        fake.tokenError = "invalid_client";
        fake.tokenStatus = 401;
        assertThrows(InvalidClientException.class, () -> provider(c).token());
        Map<String, String> form = fake.tokenForms.get(0);
        assertEquals(FakeWarehouseMcp.CLIENT_ID, form.get("client_id"));
        assertNull(form.get("client_assertion"));
        assertEquals(fake.base + "/mcp", form.get("resource"));
    }

    @Test
    void anotherKeyIsRefusedAsInvalidClient() throws Exception {
        WarehouseMcpConfiguration c = fake.config().privateKeyPem(FakeWarehouseMcp.pem(FakeWarehouseMcp.keyPair("ES256"))).build();
        InvalidClientException e = assertThrows(InvalidClientException.class, () -> provider(c).token());
        assertInstanceOf(AuthenticationException.class, e);
        assertEquals("invalid_client", e.errorCode());
        assertTrue(e.errorMessage().contains("registered key"));
        assertFalse(e.getMessage().contains("eyJ"), "never the assertion");
    }

    @Test
    void mapsEveryTokenEndpointError() {
        check("invalid_client", 401, InvalidClientException.class, AuthenticationException.class);
        check("invalid_target", 400, InvalidTargetException.class, ValidationException.class);
        check("invalid_request", 400, InvalidRequestException.class, ValidationException.class);
        check("invalid_scope", 400, InvalidScopeException.class, ValidationException.class);
        check("unsupported_grant_type", 400, UnsupportedGrantTypeException.class, ValidationException.class);
        check("unauthorized_client", 400, UnauthorizedClientException.class, AccessDeniedException.class);
        CorraServiceException e = check("temporarily_unavailable", 503, TemporarilyUnavailableException.class,
                ServiceUnavailableException.class);
        assertEquals(Duration.ofSeconds(300), e.retryAfter());
        assertTrue(e.retryable());
        assertEquals("req-token-1", e.requestId());
        CorraServiceException other = WarehouseMcpErrors.tokenError(418, "{\"error\":\"teapot\"}".getBytes(), null, null);
        assertInstanceOf(TokenExchangeException.class, other);
        assertInstanceOf(ValidationException.class, WarehouseMcpErrors.tokenError(400, "{\"error\":\"new_code\"}".getBytes(), null, null));
    }

    private CorraServiceException check(String code, int status, Class<? extends CorraServiceException> cls,
            Class<? extends CorraServiceException> category) {
        fake.tokenError = code;
        fake.tokenStatus = status;
        CorraServiceException e = assertThrows(cls, () -> provider(fake.config().build()).token());
        assertInstanceOf(category, e);
        assertEquals(code, e.errorCode());
        assertEquals(status, e.statusCode());
        assertEquals("Refused for the test: " + code, e.errorMessage());
        return e;
    }
}
