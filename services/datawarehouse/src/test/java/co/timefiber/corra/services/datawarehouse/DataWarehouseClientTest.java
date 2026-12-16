package co.timefiber.corra.services.datawarehouse;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.waiters.WaiterResponse;
import co.timefiber.corra.services.datawarehouse.internal.DataWarehouseExceptionFactory;
import co.timefiber.corra.services.datawarehouse.waiters.DataWarehouseWaiter;
import co.timefiber.corra.testing.Conformance;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.services.datawarehouse.model.*;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;

class DataWarehouseClientTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final String UPLOAD = "{\"upload_id\":\"upl_01ABC\",\"folder\":\"loans-daily\",\"file_name\":\"loans.csv\",\"status\":\"%s\","
            + "\"size_bytes\":10,\"part_size_bytes\":8388608,\"parts_total\":1,\"parts_received\":1,"
            + "\"created_at\":\"2026-12-16T10:00:00Z\",\"expires_at\":\"2026-12-17T10:00:00Z\",\"load\":{\"status\":\"%s\",\"rows_loaded\":%s}}";

    static String upload(String status, String load, String rows) {
        return String.format(UPLOAD, status, load, rows);
    }

    @Test
    void callerIdentitySendsTheTokenAndUserAgent() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/caller-identity")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withHeader("X-Request-Id", "req-42")
                .withBody("{\"access_key_id\":\"CAKQ2D7N4V6X2Z3B5C7H\",\"organisation_id\":\"org-1\",\"environment\":\"production\","
                        + "\"workspace_id\":\"ws-1\",\"folders\":[\"loans-daily\"],\"permissions\":[\"console.files.upload\"],\"new_field\":1}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            GetCallerIdentityResponse id = dw.getCallerIdentity();
            assertEquals("CAKQ2D7N4V6X2Z3B5C7H", id.accessKeyId());
            assertEquals(CallerIdentityEnvironment.PRODUCTION, id.environment());
            assertEquals(List.of("loans-daily"), id.folders());
            assertEquals("req-42", id.responseMetadata().requestId());
        }
        wm.verify(getRequestedFor(urlEqualTo("/api/public/dw/v1/caller-identity"))
                .withHeader("Authorization", equalTo("Bearer tok-1"))
                .withHeader("User-Agent", matching("corra-sdk-java/\\S+ java/\\S+ os/\\S+ service/datawarehouse")));
    }

    @Test
    void refusalsAreTypedWithTheirCodeAndRequestId() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(post(urlEqualTo("/api/public/dw/v1/uploads")).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/json").withHeader("X-Request-Id", "req-403")
                .withBody("{\"error\":{\"code\":\"FOLDER_NOT_PERMITTED\",\"message\":\"Not one of this key's folders\","
                        + "\"details\":{\"folder\":\"other\"},\"correlation_id\":\"req-403\"}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            FolderNotPermittedException e = assertThrows(FolderNotPermittedException.class,
                    () -> dw.createUpload(r -> r.folder("other").fileName("a.csv").sizeBytes(10L)));
            assertEquals("FOLDER_NOT_PERMITTED", e.errorCode());
            assertEquals("req-403", e.requestId());
            assertEquals(403, e.statusCode());
            assertEquals("other", e.details().get("folder"));
            assertEquals("Corra Data Warehouse", e.serviceName());
        }
        wm.verify(1, postRequestedFor(urlEqualTo("/api/public/dw/v1/uploads")));
    }

    @Test
    void unknownCodesFallBackToTheServiceException() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse().withStatus(418)
                .withBody("{\"error\":{\"code\":\"BRAND_NEW_CODE\",\"message\":\"m\",\"details\":{}}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            DataWarehouseException e = assertThrows(DataWarehouseException.class, () -> dw.getUpload(r -> r.uploadId("upl_1")));
            assertEquals("BRAND_NEW_CODE", e.errorCode());
            assertEquals(DataWarehouseException.class, e.getClass());
        }
    }

    @Test
    void createIsRetriedWithTheSameIdempotencyKeyAndBody() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(post(urlEqualTo("/api/public/dw/v1/uploads")).inScenario("c").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503).withHeader("Retry-After", "1")
                        .withBody("{\"error\":{\"code\":\"DOWNSTREAM_UNAVAILABLE\",\"message\":\"later\",\"details\":{}}}"))
                .willSetStateTo("2"));
        wm.stubFor(post(urlEqualTo("/api/public/dw/v1/uploads")).inScenario("c").whenScenarioStateIs("2")
                .willReturn(aResponse().withStatus(500).withBody("{\"error\":{\"code\":\"INTERNAL_ERROR\",\"message\":\"x\",\"details\":{}}}"))
                .willSetStateTo("3"));
        wm.stubFor(post(urlEqualTo("/api/public/dw/v1/uploads")).inScenario("c").whenScenarioStateIs("3")
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody(upload("uploading", "none", "null"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            CreateUploadResponse u = dw.createUpload(r -> r.folder("loans-daily").fileName("loans.csv").sizeBytes(10L));
            assertEquals("upl_01ABC", u.uploadId());
            assertEquals(UploadStatus.UPLOADING, u.status());
            assertEquals(LoadStatus.NONE, u.load().status());
        }
        List<LoggedRequest> reqs = wm.findAll(postRequestedFor(urlEqualTo("/api/public/dw/v1/uploads")));
        assertEquals(3, reqs.size());
        String key = reqs.get(0).getHeader("Idempotency-Key");
        assertTrue(key != null && key.length() >= 8);
        for (LoggedRequest r : reqs) {
            assertEquals(key, r.getHeader("Idempotency-Key"));
        }
        wm.verify(postRequestedFor(urlEqualTo("/api/public/dw/v1/uploads"))
                .withRequestBody(equalToJson("{\"folder\":\"loans-daily\",\"file_name\":\"loans.csv\",\"size_bytes\":10}")));
    }

    @Test
    void otherClientErrorsAreNotRetried() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse().withStatus(404)
                .withBody("{\"error\":{\"code\":\"NOT_FOUND\",\"message\":\"no\",\"details\":{}}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            assertThrows(NotFoundException.class, () -> dw.getUpload(r -> r.uploadId("upl_1")));
        }
        wm.verify(1, getRequestedFor(urlEqualTo("/api/public/dw/v1/uploads/upl_1")));
    }

    @Test
    void anExpiredTokenIsRefreshedOnceAndTheCallRetried() {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("tok").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"access_token\":\"old\",\"expires_in\":900}"))
                .willSetStateTo("new"));
        wm.stubFor(post(urlEqualTo("/oauth2/token")).inScenario("tok").whenScenarioStateIs("new")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"access_token\":\"new\",\"expires_in\":900}")));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).withHeader("Authorization", equalTo("Bearer old"))
                .willReturn(aResponse().withStatus(401).withHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                        .withBody("{\"error\":{\"code\":\"TOKEN_EXPIRED\",\"message\":\"expired\",\"details\":{}}}")));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).withHeader("Authorization", equalTo("Bearer new"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(upload("uploaded", "loaded", "12"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            GetUploadResponse u = dw.getUpload(r -> r.uploadId("upl_1"));
            assertEquals(Long.valueOf(12), u.load().rowsLoaded().longValue() == 12 ? Long.valueOf(12) : null);
        }
        wm.verify(2, postRequestedFor(urlEqualTo("/oauth2/token")));
    }

    @Test
    void aSecondUnauthorizedIsThrown() {
        TestSupport.stubToken(wm, "tok-x");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse().withStatus(401)
                .withBody("{\"error\":{\"code\":\"TOKEN_INVALID\",\"message\":\"revoked\",\"details\":{}}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            assertThrows(TokenInvalidException.class, () -> dw.getUpload(r -> r.uploadId("upl_1")));
        }
        wm.verify(2, getRequestedFor(urlEqualTo("/api/public/dw/v1/uploads/upl_1")));
    }

    @Test
    void paginatorFollowsNextToken() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlPathEqualTo("/api/public/dw/v1/drop-folders")).withQueryParam("next_token", matching(".*")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"name\":\"c\",\"source_id\":\"s3\",\"source_name\":\"C\"}],\"next_token\":null}")));
        wm.stubFor(get(urlPathEqualTo("/api/public/dw/v1/drop-folders")).atPriority(5)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"name\":\"a\",\"source_id\":\"s1\",\"source_name\":\"A\"},"
                                + "{\"name\":\"b\",\"source_id\":\"s2\",\"source_name\":\"B\"}],\"next_token\":\"p2\"}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            List<String> names = dw.listDropFoldersPaginator(r -> r.maxResults(2)).items().stream().map(DropFolder::name)
                    .collect(Collectors.toList());
            assertEquals(List.of("a", "b", "c"), names);
        }
        wm.verify(getRequestedFor(urlEqualTo("/api/public/dw/v1/drop-folders?max_results=2&next_token=p2")));
    }

    @Test
    void newEnumValuesAreTolerated() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(upload("archived", "queued_elsewhere", "null"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            GetUploadResponse u = dw.getUpload(r -> r.uploadId("upl_1"));
            assertEquals(UploadStatus.UNKNOWN_TO_SDK_VERSION, u.status());
            assertEquals("archived", u.statusAsString());
        }
    }

    @Test
    void waiterPollsUntilLoaded() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).inScenario("w").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(upload("uploaded", "waiting", "null")))
                .willSetStateTo("loading"));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).inScenario("w").whenScenarioStateIs("loading")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(upload("uploaded", "loading", "null")))
                .willSetStateTo("loaded"));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).inScenario("w").whenScenarioStateIs("loaded")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(upload("uploaded", "loaded", "1200"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            GetUploadResponse loaded = dw.waiter()
                    .waitUntilUploadLoaded(r -> r.uploadId("upl_1"), c -> c.delay(Duration.ofMillis(1)))
                    .matched().response().orElseThrow();
            assertEquals(LoadStatus.LOADED, loaded.load().status());
            assertEquals(1200L, loaded.load().rowsLoaded().longValue());
        }
    }

    @Test
    void waiterFailsWhenTheFileIsHeld() {
        // Deliberately changed (sdkregen BRIEF item 7, one behaviour in all three SDKs): a held load was a success.
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(upload("uploaded", "held", "null"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            WaiterFailureException e = assertThrows(WaiterFailureException.class,
                    () -> dw.waiter().waitUntilUploadLoaded(r -> r.uploadId("upl_1"), c -> c.delay(Duration.ofMillis(1))));
            assertTrue(e.getMessage().contains("held"), e.getMessage());
            // The completed-upload waiter is satisfied by the same answer: the file is in the folder.
            assertEquals(UploadStatus.UPLOADED, dw.waiter().waitUntilUploadCompleted(r -> r.uploadId("upl_1"))
                    .matched().response().orElseThrow().status());
        }
    }

    @Test
    void pipelineRunWaiter() {
        TestSupport.stubToken(wm, "tok-1");
        String run = "{\"run_id\":\"run_41\",\"runtime_run_id\":\"m\",\"pipeline_id\":\"pl\",\"state\":\"%s\",\"status\":\"%s\","
                + "\"sync_status\":\"synced\",\"trigger_source\":\"manual\",\"tasks\":[]}";
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/pipelines/pl/runs/run_41")).inScenario("run").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(String.format(run, "running", "running")))
                .willSetStateTo("done"));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/pipelines/pl/runs/run_41")).inScenario("run").whenScenarioStateIs("done")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(String.format(run, "success", "succeeded"))));
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/pipelines/pl/runs/run_42")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(String.format(run, "skipped", "skipped").replace("run_41", "run_42"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            WaiterResponse<GetPipelineRunResponse> ok = dw.waiter().waitUntilPipelineRunComplete(r -> r.pipelineId("pl").runId("run_41"),
                    c -> c.delay(Duration.ofMillis(1)));
            assertEquals(2, ok.attemptsExecuted());
            assertThrows(WaiterFailureException.class, () -> dw.waiter().waitUntilPipelineRunComplete(r -> r.pipelineId("pl").runId("run_42")));
        }
    }

    @Test
    void waiterStatesExistInTheContract() throws Exception {
        JsonNode c = Conformance.contract("corra-datawarehouse-2026-12-16.yaml");
        Set<String> load = Conformance.states(c, "Upload", "load/status");
        Set<String> status = Conformance.states(c, "Upload", "status");
        Conformance.assertStatesExist(load, DataWarehouseWaiter.UPLOAD_LOADED_SUCCESS);
        Conformance.assertStatesExist(load, DataWarehouseWaiter.UPLOAD_LOADED_FAILURE_LOAD);
        Conformance.assertStatesExist(status, DataWarehouseWaiter.UPLOAD_FAILURE);
        Conformance.assertStatesExist(status, DataWarehouseWaiter.UPLOAD_COMPLETED_SUCCESS);
        // PipelineRun.status has no enum: its states are listed in its description.
        Set<String> run = Conformance.states(c, "PipelineRun", "status");
        Conformance.assertStatesExist(run, DataWarehouseWaiter.PIPELINE_RUN_SUCCESS);
        Conformance.assertStatesExist(run, DataWarehouseWaiter.PIPELINE_RUN_FAILURE);
    }

    @Test
    void exceptionNamesMatchTheCanonicalTable() throws Exception {
        Conformance.assertExceptionNames("datawarehouse", DataWarehouseExceptionFactory.codes(), DataWarehouseException.class);
        assertTrue(AccessDeniedException.class.isAssignableFrom(FolderNotPermittedException.class));
    }

    @Test
    void generatedCodeIsTenantNeutral() throws Exception {
        Conformance.assertTenantNeutral();
    }

    @Test
    void unknownCodeWithACategoryStatus() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse().withStatus(403)
                .withBody("{\"error\":{\"code\":\"BRAND_NEW_CODE\",\"message\":\"m\",\"details\":{}}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            CorraServiceException e = assertThrows(CorraServiceException.class, () -> dw.getUpload(r -> r.uploadId("upl_1")));
            assertEquals(AccessDeniedException.class, e.getClass());
        }
    }

    @Test
    void waiterThrowsWhenTheUploadExpired() {
        TestSupport.stubToken(wm, "tok-1");
        wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(upload("expired", "none", "null"))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            WaiterFailureException e = assertThrows(WaiterFailureException.class,
                    () -> dw.waiter().waitUntilUploadLoaded(r -> r.uploadId("upl_1"), c -> c.delay(Duration.ofMillis(1))));
            assertTrue(e.getMessage().contains("expired"));
        }
    }

    @Test
    void missingPathParameterIsAClientError() {
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            assertThrows(CorraClientException.class, () -> dw.getUpload(r -> { }));
        }
    }

    @Test
    void requestLogsNeverContainTokens() {
        Logger log = (Logger) LoggerFactory.getLogger("co.timefiber.corra");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        log.addAppender(appender);
        Level before = log.getLevel();
        log.setLevel(Level.DEBUG);
        try {
            TestSupport.stubToken(wm, "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJDQUsifQ.c2lnbmF0dXJlLXZhbHVl");
            wm.stubFor(get(urlEqualTo("/api/public/dw/v1/uploads/upl_1")).willReturn(aResponse()
                    .withHeader("Content-Type", "application/json").withHeader("X-Request-Id", "req-log").withBody(upload("uploaded", "loaded", "1"))));
            try (DataWarehouseClient dw = TestSupport.client(wm)) {
                dw.getUpload(r -> r.uploadId("upl_1"));
            }
        } finally {
            log.detachAppender(appender);
            log.setLevel(before);
        }
        String all = appender.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
        assertTrue(all.contains("GetUpload GET /dw/v1/uploads/upl_1 -> 200"), all);
        assertTrue(all.contains("req-log"), all);
        assertFalse(all.contains("eyJhbGciOiJSUzI1NiJ9"), all);
        assertFalse(all.contains(TestSupport.SECRET), all);
    }
}
