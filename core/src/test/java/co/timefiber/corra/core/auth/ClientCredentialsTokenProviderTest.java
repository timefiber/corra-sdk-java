package co.timefiber.corra.core.auth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.TokenExchangeException;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ClientCredentialsTokenProviderTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String SECRET = "Sx9_secret-ACCESS-key-0123456789abcdefgh";

    /** A clock tests move forward. */
    static final class MovableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-16T10:00:00Z"));

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    private ClientCredentialsTokenProvider provider(Clock clock) {
        return ClientCredentialsTokenProvider.builder()
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", SECRET)))
                .tokenEndpoint(URI.create(wm.baseUrl() + "/oauth2/token"))
                .resource("urn:corra:api:datawarehouse")
                .clock(clock)
                .sleeper(d -> { })
                .build();
    }

    private static void tokenAnswers(String token) {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":900}")));
    }

    @Test
    void exchangesWithClientSecretBasicAndTheProductResource() {
        tokenAnswers("tok-1");
        assertEquals("tok-1", provider(Clock.systemUTC()).resolveToken());
        String basic = Base64.getEncoder().encodeToString(("CAKQ2D7N4V6X2Z3B5C7H:" + SECRET).getBytes());
        wm.verify(postRequestedFor(urlEqualTo("/oauth2/token"))
                .withHeader("Authorization", equalTo("Basic " + basic))
                .withHeader("Content-Type", equalTo("application/x-www-form-urlencoded"))
                .withRequestBody(equalTo("grant_type=client_credentials&resource=urn%3Acorra%3Aapi%3Adatawarehouse")));
    }

    @Test
    void cachesUntilSixtySecondsAreLeft() {
        MovableClock clock = new MovableClock();
        ClientCredentialsTokenProvider p = provider(clock);
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("rotate").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"first\",\"expires_in\":900}")).willSetStateTo("second"));
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("rotate").whenScenarioStateIs("second")
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"second\",\"expires_in\":900}")));
        assertEquals("first", p.resolveToken());
        clock.now.set(clock.now.get().plusSeconds(830));
        assertEquals("first", p.resolveToken());
        wm.verify(1, postRequestedFor(urlEqualTo("/oauth2/token")));
        clock.now.set(clock.now.get().plusSeconds(15)); // 55 s left: renew
        assertEquals("second", p.resolveToken());
        wm.verify(2, postRequestedFor(urlEqualTo("/oauth2/token")));
    }

    @Test
    void refreshAfterRejectionFetchesOnceForManyCallers() {
        tokenAnswers("tok-a");
        ClientCredentialsTokenProvider p = provider(Clock.systemUTC());
        String t = p.resolveToken();
        tokenAnswers("tok-b");
        assertEquals("tok-b", p.refreshAfterRejection(t));
        assertEquals("tok-b", p.refreshAfterRejection(t)); // a second caller with the old token gets the new one
        wm.verify(2, postRequestedFor(urlEqualTo("/oauth2/token")));
    }

    @Test
    void invalidClientIsATypedErrorWithoutTheSecret() {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/json").withHeader("X-Request-Id", "req-token-1")
                .withBody("{\"error\":\"invalid_client\",\"error_description\":\"Unknown access key\"}")));
        TokenExchangeException e = assertThrows(TokenExchangeException.class, () -> provider(Clock.systemUTC()).resolveToken());
        assertEquals("invalid_client", e.errorCode());
        assertEquals(401, e.statusCode());
        assertEquals("req-token-1", e.requestId());
        assertFalse(e.getMessage().contains(SECRET));
        wm.verify(1, postRequestedFor(urlEqualTo("/oauth2/token")));
    }

    @Test
    void throttledTokenRequestsAreRetried() {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("t").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1")
                        .withBody("{\"error\":\"rate_limited\"}")).willSetStateTo("ok"));
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("t").whenScenarioStateIs("ok")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"access_token\":\"t2\",\"expires_in\":900}")));
        assertEquals("t2", provider(Clock.systemUTC()).resolveToken());
    }

    @Test
    void invalidTargetExplainsTheMissingRole() {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).withRequestBody(containing("resource="))
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":\"invalid_target\"}")));
        TokenExchangeException e = assertThrows(TokenExchangeException.class, () -> provider(Clock.systemUTC()).resolveToken());
        assertTrue(e.getMessage().contains("holds no role"));
    }
}
