package co.timefiber.corra.services.intelligence;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;

import co.timefiber.corra.core.Cell;
import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.RateLimit;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ResourceNotFoundException;
import co.timefiber.corra.core.exception.ServiceUnavailableException;
import co.timefiber.corra.core.exception.ThrottlingException;
import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.services.intelligence.internal.IntelligenceExceptionFactory;
import co.timefiber.corra.services.intelligence.waiters.IntelligenceWaiter;
import co.timefiber.corra.testing.Conformance;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.Set;
import co.timefiber.corra.core.exception.OperationNotAvailableException;
import co.timefiber.corra.core.internal.BaseClientBuilder;
import co.timefiber.corra.core.internal.SystemSettings;
import co.timefiber.corra.services.intelligence.internal.DefaultIntelligenceClient;
import co.timefiber.corra.services.intelligence.model.*;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.net.URI;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class IntelligenceClientTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @SuppressWarnings("unchecked")
    static IntelligenceClient client(boolean planned) {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"tok-ai\",\"expires_in\":900}")));
        IntelligenceClientBuilder b = IntelligenceClient.builder()
                .endpointOverride(URI.create(wm.baseUrl() + "/v1/analytics"))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")))
                .overrideConfiguration(c -> c.enablePlannedOperations(planned));
        BaseClientBuilder<IntelligenceClientBuilder, IntelligenceClient> base = (BaseClientBuilder<IntelligenceClientBuilder, IntelligenceClient>) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(d -> { });
        return b.build();
    }

    @Test
    void listWorkspacesIsPlannedAndRefusedBeforeSending() {
        try (IntelligenceClient ai = client(false)) {
            OperationNotAvailableException e = assertThrows(OperationNotAvailableException.class, () -> ai.listWorkspaces());
            assertEquals("ListWorkspaces", e.operationName());
        }
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void formerlyPlannedListDashboardsNowSends() {
        // Deliberately changed: Corra Intelligence contract 2026-12-16 (c7744e1a) makes 64 of 65 operations available.
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[],\"next_token\":null}")));
        try (IntelligenceClient ai = client(false)) {
            assertTrue(ai.listDashboards().items().isEmpty());
        }
        wm.verify(1, getRequestedFor(urlPathEqualTo("/v1/analytics/dashboards")));
    }

    @Test
    void plannedOperationsCanBeEnabledFromTheEnvironment() {
        client(false).close(); // stubs the token endpoint
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/auth/workspaces")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[],\"next_token\":null}")));
        IntelligenceClientBuilder b = IntelligenceClient.builder()
                .endpointOverride(URI.create(wm.baseUrl() + "/v1/analytics"))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")));
        ((BaseClientBuilder<?, ?>) (Object) b).systemSettings(SystemSettings.of(Map.of("CORRA_ENABLE_PLANNED_OPERATIONS", "true"),
                Collections.emptyMap(), Paths.get("/nonexistent")));
        try (IntelligenceClient ai = b.build()) {
            ai.listWorkspaces();
        }
        wm.verify(1, getRequestedFor(urlPathEqualTo("/v1/analytics/auth/workspaces")));
    }

    @Test
    void cellSelectsTheEndpoints() {
        IntelligenceClientBuilder b = IntelligenceClient.builder().cell(Cell.NG)
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "x-0123456789")));
        ((BaseClientBuilder<?, ?>) (Object) b)
                .systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        try (IntelligenceClient ai = b.build()) {
            DefaultIntelligenceClient d = (DefaultIntelligenceClient) ai;
            assertEquals(URI.create("https://ng.corra.timefiber.co/v1/analytics"), d.runtime().endpoint());
            assertEquals(URI.create("https://ng-id.corra.timefiber.co/oauth2/token"), d.runtime().tokenProvider().tokenEndpoint());
            assertEquals("urn:corra:api:intelligence", d.runtime().tokenProvider().resource());
        }
    }

    @Test
    void noCellIsAClearError() {
        IntelligenceClientBuilder b = IntelligenceClient.builder();
        ((BaseClientBuilder<?, ?>) (Object) b)
                .systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        CorraClientException e = assertThrows(CorraClientException.class, b::build);
        assertEquals(true, e.getMessage().contains("CORRA_REGION"));
    }

    @Test
    void cellFromTheEnvironment() {
        IntelligenceClientBuilder b = IntelligenceClient.builder()
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "x-0123456789")));
        ((BaseClientBuilder<?, ?>) (Object) b)
                .systemSettings(SystemSettings.of(Map.of("CORRA_REGION", "stg"), Collections.emptyMap(), Paths.get("/nonexistent")));
        try (IntelligenceClient ai = b.build()) {
            assertEquals(URI.create("https://stg.corra.timefiber.co/v1/analytics"), ((DefaultIntelligenceClient) ai).runtime().endpoint());
        }
    }

    @Test
    void dashboardsPaginatorFollowsNextToken() {
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).withQueryParam("next_token", equalTo("n2")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"dashboard_id\":\"d3\",\"title\":\"Branches\"}],\"next_token\":null}")));
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).atPriority(5)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"dashboard_id\":\"d1\",\"title\":\"Loans\"},{\"dashboard_id\":\"d2\",\"title\":\"Deposits\"}],"
                                + "\"next_token\":\"n2\"}")));
        try (IntelligenceClient ai = client(true)) {
            List<String> ids = ai.listDashboardsPaginator(r -> r.maxResults(2)).items().stream().map(DashboardListItem::dashboardId)
                    .collect(Collectors.toList());
            assertEquals(List.of("d1", "d2", "d3"), ids);
        }
        wm.verify(getRequestedFor(urlPathEqualTo("/v1/analytics/dashboards")).withQueryParam("max_results", equalTo("2"))
                .withQueryParam("next_token", equalTo("n2")));
    }

    @Test
    void askIsRetriedWithTheSameIdempotencyKey() {
        // Deliberately changed: AskInsightsAgent now takes Idempotency-Key (contract c7744e1a), so a 500 is retried.
        wm.stubFor(post(urlEqualTo("/v1/analytics/ai/chat")).inScenario("ask").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500).withBody("{\"error\":{\"code\":\"INTERNAL_SERVER_ERROR\",\"message\":\"x\"}}"))
                .willSetStateTo("2"));
        wm.stubFor(post(urlEqualTo("/v1/analytics/ai/chat")).inScenario("ask").whenScenarioStateIs("2")
                .willReturn(aResponse().withStatus(409).withHeader("Retry-After", "1")
                        .withBody("{\"error\":{\"code\":\"IDEMPOTENCY_KEY_IN_USE\",\"message\":\"still running\"}}"))
                .willSetStateTo("3"));
        wm.stubFor(post(urlEqualTo("/v1/analytics/ai/chat")).inScenario("ask").whenScenarioStateIs("3")
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withHeader("Idempotency-Replayed", "true")
                        .withBody("{\"chat_id\":\"c\",\"session_id\":\"s\",\"message_id\":\"m\"}")));
        try (IntelligenceClient ai = client(true)) {
            AskInsightsAgentResponse r = ai.askInsightsAgent(q -> q.message("Loan arrears by branch?"));
            assertTrue(r.responseMetadata().idempotencyReplayed());
        }
        List<LoggedRequest> sent = wm.findAll(postRequestedFor(urlEqualTo("/v1/analytics/ai/chat")));
        assertEquals(3, sent.size());
        String key = sent.get(0).getHeader("Idempotency-Key");
        assertTrue(key.matches("[0-9a-f-]{36}"), key);
        for (LoggedRequest x : sent) {
            assertEquals(key, x.getHeader("Idempotency-Key"));
        }
    }

    @Test
    void xCorraIdempotentPostIsRetriedLikeARead() {
        wm.stubFor(post(urlEqualTo("/v1/analytics/query/execute")).inScenario("q").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(502)).willSetStateTo("ok"));
        wm.stubFor(post(urlEqualTo("/v1/analytics/query/execute")).inScenario("q").whenScenarioStateIs("ok")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"columns\":[],\"data\":[]}")));
        try (IntelligenceClient ai = client(true)) {
            ai.executeQuery(r -> r.sql("select 1"));
        }
        wm.verify(2, postRequestedFor(urlEqualTo("/v1/analytics/query/execute")));
        assertEquals(null, wm.findAll(postRequestedFor(urlEqualTo("/v1/analytics/query/execute"))).get(0).getHeader("Idempotency-Key"));
    }

    @Test
    void aChangeWithoutKeyIsNotRetriedAfterAServerError() {
        wm.stubFor(patch(urlEqualTo("/v1/analytics/ai/schedules/s-1")).willReturn(aResponse().withStatus(500)
                .withBody("{\"error\":{\"code\":\"INTERNAL_SERVER_ERROR\",\"message\":\"x\",\"details\":{}}}")));
        try (IntelligenceClient ai = client(true)) {
            CorraServiceException e = assertThrows(CorraServiceException.class, () -> ai.updateScheduledAnalysis(r -> r.scheduleId("s-1").version(1)));
            assertTrue(e instanceof InternalServerErrorException);
            assertTrue(e instanceof ServiceUnavailableException);
        }
        wm.verify(1, patchRequestedFor(urlEqualTo("/v1/analytics/ai/schedules/s-1")));
    }

    @Test
    void retryAfterLongerThanTheSdkHonoursIsThrownAtOnce() {
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "300")
                .withBody("{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"slow down\"}}")));
        try (IntelligenceClient ai = client(true)) {
            ThrottlingException e = assertThrows(ThrottlingException.class, () -> ai.listDashboards());
            assertEquals("RATE_LIMITED", e.errorCode());
        }
        wm.verify(1, getRequestedFor(urlPathEqualTo("/v1/analytics/dashboards")));
    }

    @Test
    void retryAfterIsHonoured() {
        List<Duration> waits = new java.util.ArrayList<>();
        client(false).close(); // stubs the token endpoint
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).inScenario("t").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "7")
                        .withBody("{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"slow down\"}}")).willSetStateTo("ok"));
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).inScenario("t").whenScenarioStateIs("ok")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"items\":[],\"next_token\":null}")));
        IntelligenceClientBuilder b = IntelligenceClient.builder()
                .endpointOverride(URI.create(wm.baseUrl() + "/v1/analytics"))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")));
        BaseClientBuilder<?, ?> base = (BaseClientBuilder<?, ?>) (Object) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(waits::add);
        try (IntelligenceClient ai = b.build()) {
            ai.listDashboards();
        }
        assertEquals(1, waits.size());
        assertTrue(waits.get(0).compareTo(Duration.ofSeconds(7)) >= 0, waits.toString());
    }

    @Test
    void requestValidationHasOneCodeInEverySdk() {
        wm.stubFor(get(urlPathEqualTo("/v1/analytics/dashboards")).willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                .withBody("{\"detail\":[{\"loc\":[\"query\",\"max_results\"],\"msg\":\"too big\",\"type\":\"less_than_equal\"}]}")));
        try (IntelligenceClient ai = client(true)) {
            RequestValidationFailedException e = assertThrows(RequestValidationFailedException.class,
                    () -> ai.listDashboards(r -> r.maxResults(1000)));
            assertTrue(e instanceof ValidationException);
        }
    }

    @Test
    void callerIdentityAndRateLimit() {
        wm.stubFor(get(urlEqualTo("/v1/analytics/caller-identity")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withHeader("X-Request-ID", "rq-9").withHeader("RateLimit-Policy", "\"access-key\";q=100;w=60")
                .withHeader("RateLimit", "\"access-key\";r=99;t=59")
                .withBody("{\"organisation_id\":\"7d3c1a2e-5b6f-4c8d-9e0a-1b2c3d4e5f60\",\"principal_type\":\"access_key\","
                        + "\"access_key_id\":\"CAKQ2D7N4V6X2Z3B5C7H\",\"roles\":[\"analyst\"],\"permissions\":[]}")));
        try (IntelligenceClient ai = client(false)) {
            GetCallerIdentityResponse me = ai.getCallerIdentity();
            assertEquals("CAKQ2D7N4V6X2Z3B5C7H", me.accessKeyId());
            assertEquals(List.of("analyst"), me.roles());
            assertEquals("rq-9", me.responseMetadata().requestId());
            assertEquals(200, me.responseMetadata().statusCode());
            RateLimit rl = me.responseMetadata().rateLimit().orElseThrow();
            assertEquals(100, rl.limit().getAsInt());
            assertEquals(99, rl.remaining().getAsInt());
            assertEquals(59, rl.resetSeconds().getAsInt());
            assertEquals("access-key", rl.policy());
        }
    }

    @Test
    void unknownCodesFallBackToTheirStatusCategory() {
        wm.stubFor(get(urlEqualTo("/v1/analytics/dashboards/d-x")).willReturn(aResponse().withStatus(404)
                .withBody("{\"error\":{\"code\":\"CHART_GONE_SOMEWHERE\",\"message\":\"x\"}}")));
        try (IntelligenceClient ai = client(true)) {
            CorraServiceException e = assertThrows(CorraServiceException.class, () -> ai.getDashboard(r -> r.dashboardId("d-x")));
            assertEquals(ResourceNotFoundException.class, e.getClass());
            assertEquals("CHART_GONE_SOMEWHERE", e.errorCode());
        }
    }

    @Test
    void exceptionNamesMatchTheCanonicalTable() throws Exception {
        Conformance.assertExceptionNames("intelligence", IntelligenceExceptionFactory.codes(), IntelligenceException.class);
    }

    @Test
    void generatedCodeIsTenantNeutral() throws Exception {
        Conformance.assertTenantNeutral("GetChartDataRequest:countries");
    }

    @Test
    void waiterStatesExistInTheContract() throws Exception {
        JsonNode c = Conformance.contract("corra-intelligence-2026-12-16.yaml");
        Set<String> analysis = Conformance.states(c, "AnalysisRun", "status");
        Conformance.assertStatesExist(analysis, IntelligenceWaiter.ANALYSIS_RUN_SUCCESS);
        Conformance.assertStatesExist(analysis, IntelligenceWaiter.ANALYSIS_RUN_FAILURE);
        Set<String> discovery = Conformance.states(c, "DataSourceRun", "status");
        Conformance.assertStatesExist(discovery, IntelligenceWaiter.DISCOVERY_RUN_SUCCESS);
        Conformance.assertStatesExist(discovery, IntelligenceWaiter.DISCOVERY_RUN_FAILURE);
        Set<String> scheduled = Conformance.states(c, "RunDetailOut", "status");
        Conformance.assertStatesExist(scheduled, IntelligenceWaiter.SCHEDULED_ANALYSIS_RUN_SUCCESS);
        Conformance.assertStatesExist(scheduled, IntelligenceWaiter.SCHEDULED_ANALYSIS_RUN_FAILURE);
    }

    @Test
    void waitersEndOnSuccessAndFailure() {
        wm.stubFor(get(urlEqualTo("/v1/analytics/ai/schedules/s1/runs/r1")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"run_id\":\"r1\",\"status\":\"blocked\"}")));
        wm.stubFor(get(urlEqualTo("/v1/analytics/ai/chat/messages/m1/insights")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"ready\":true,\"insights\":null,\"unavailable\":true,\"follow_ups\":null,\"credits_charged\":null}")));
        try (IntelligenceClient ai = client(true)) {
            WaiterFailureException e = assertThrows(WaiterFailureException.class,
                    () -> ai.waiter().waitUntilScheduledAnalysisRunComplete(r -> r.scheduleId("s1").runId("r1")));
            assertTrue(e.getMessage().contains("blocked"), e.getMessage());
            // unavailable=true ends the wait too (no insights could be written: stop polling), as in every Corra SDK.
            GetAnswerInsightsResponse none = ai.waiter().waitUntilAnswerInsightsReady(r -> r.messageId("m1")).matched().response().orElseThrow();
            assertTrue(none.unavailable());
        }
    }
}
