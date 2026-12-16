package co.timefiber.corra.services.dbaas;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.ConflictException;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.FieldError;
import co.timefiber.corra.core.exception.ResourceNotFoundException;
import co.timefiber.corra.core.exception.ValidationException;
import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.core.internal.BaseClientBuilder;
import co.timefiber.corra.core.internal.SystemSettings;
import co.timefiber.corra.services.dbaas.internal.DbaasExceptionFactory;
import co.timefiber.corra.services.dbaas.model.*;
import co.timefiber.corra.testing.Conformance;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.net.URI;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;

class DbaasFeaturesTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().extensions(new SealingTransformer())).build();

    static final String ORG = "7d3c1a2e-0000-4000-8000-000000000001";
    static final String DB = "6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20";
    static final String PROBLEM = "application/problem+json";
    final List<Duration> waits = new ArrayList<>();

    @SuppressWarnings("unchecked")
    DbaasClient client() {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"tok-db-secret-value\",\"expires_in\":900}")));
        DbaasClientBuilder b = DbaasClient.builder()
                .endpointOverride(URI.create(wm.baseUrl()))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")))
                .organisationId(ORG);
        BaseClientBuilder<DbaasClientBuilder, DbaasClient> base = (BaseClientBuilder<DbaasClientBuilder, DbaasClient>) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(waits::add);
        return b.build();
    }

    static String problem(int status, String code, String extra) {
        return "{\"type\":\"urn:corra:dbaas:problem:" + code + "\",\"title\":\"t\",\"status\":" + status + ",\"code\":\"" + code + "\","
                + "\"detail\":\"d\",\"request_id\":\"cr-" + status + "\"" + extra + "}";
    }

    @Test
    void problemFieldsReachTheException() {
        wm.stubFor(post(urlEqualTo("/v1/databases/" + DB + "/users")).willReturn(aResponse().withStatus(400).withHeader("Content-Type", PROBLEM)
                .withHeader("Corra-Request-Id", "cr-h")
                .withBody(problem(400, "validation_failed", ",\"retryable\":false,\"errors\":[{\"pointer\":\"/username\",\"code\":\"pattern\","
                        + "\"message\":\"Lower-case letters, digits and _ only\"}]"))));
        wm.stubFor(get(urlEqualTo("/v1/databases/" + DB)).willReturn(aResponse().withStatus(403).withHeader("Content-Type", PROBLEM)
                .withBody(problem(403, "permission_denied", ",\"required_permission\":\"database.read\""))));
        try (DbaasClient db = client()) {
            ValidationFailedException v = assertThrows(ValidationFailedException.class,
                    () -> db.createDatabaseUser(r -> r.databaseId(DB).username("Bad-Name")));
            assertTrue(v instanceof ValidationException);
            assertEquals(List.of(new FieldError("/username", "pattern", "Lower-case letters, digits and _ only")), v.errors());
            assertFalse(v.retryable());
            assertEquals("cr-h", v.requestId());
            PermissionDeniedException p = assertThrows(PermissionDeniedException.class, () -> db.getDatabase(r -> r.databaseId(DB)));
            assertTrue(p instanceof AccessDeniedException);
            assertEquals("database.read", p.requiredPermission());
        }
        wm.verify(1, postRequestedFor(urlEqualTo("/v1/databases/" + DB + "/users")));
    }

    @Test
    void idempotencyKeyReusedIsTyped() {
        wm.stubFor(post(urlEqualTo("/v1/databases/" + DB + "/backups")).willReturn(aResponse().withStatus(422).withHeader("Content-Type", PROBLEM)
                .withBody(problem(422, "idempotency_key_reused", ""))));
        try (DbaasClient db = client()) {
            IdempotencyKeyReusedException e = assertThrows(IdempotencyKeyReusedException.class,
                    () -> db.createBackup(r -> r.databaseId(DB).idempotencyKey("my-key-0001")));
            assertTrue(e instanceof ValidationException);
        }
        wm.verify(1, postRequestedFor(urlEqualTo("/v1/databases/" + DB + "/backups")).withHeader("Idempotency-Key", equalTo("my-key-0001")));
    }

    @Test
    void inProgressIsRetriedWithTheSameKeyAfterRetryAfterSeconds() {
        String path = "/v1/databases/" + DB + "/backups";
        wm.stubFor(post(urlEqualTo(path)).inScenario("b").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withHeader("Content-Type", PROBLEM)
                        .withBody(problem(409, "idempotency_request_in_progress", ",\"retryable\":true,\"retry_after_seconds\":3")))
                .willSetStateTo("2"));
        wm.stubFor(post(urlEqualTo(path)).inScenario("b").whenScenarioStateIs("2")
                .willReturn(aResponse().withStatus(503).withHeader("Content-Type", PROBLEM).withHeader("Retry-After", "2")
                        .withBody(problem(503, "service_unavailable", ""))).willSetStateTo("3"));
        wm.stubFor(post(urlEqualTo(path)).inScenario("b").whenScenarioStateIs("3")
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json").withHeader("Idempotent-Replayed", "true")
                        .withBody("{\"status\":\"started\",\"resource\":{\"type\":\"backup\",\"id\":\"bk-1\"},\"operation\":{\"id\":\"op-1\"}}")));
        try (DbaasClient db = client()) {
            CreateBackupResponse r = db.createBackup(q -> q.databaseId(DB).label("x"));
            assertTrue(r.responseMetadata().idempotencyReplayed(), "DBaaS's Idempotent-Replayed alias");
            assertEquals(202, r.responseMetadata().statusCode());
        }
        List<LoggedRequest> sent = wm.findAll(postRequestedFor(urlEqualTo(path)));
        assertEquals(3, sent.size());
        assertEquals(1, sent.stream().map(x -> x.getHeader("Idempotency-Key")).distinct().count());
        assertTrue(waits.get(0).compareTo(Duration.ofSeconds(3)) >= 0, waits.toString());
        assertTrue(waits.get(1).compareTo(Duration.ofSeconds(2)) >= 0, waits.toString());
    }

    @Test
    void deprecationIsWarnedOncePerClientAndOperation() {
        Logger log = (Logger) LoggerFactory.getLogger("co.timefiber.corra.deprecation");
        ListAppender<ILoggingEvent> app = new ListAppender<>();
        app.start();
        log.addAppender(app);
        wm.stubFor(get(urlPathEqualTo("/v1/databases")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withHeader("Deprecation", "@1767225600").withHeader("Sunset", "Thu, 01 Jul 2027 00:00:00 GMT")
                .withHeader("Link", "<https://ng-dbaas-console.corra.timefiber.co/docs/guides/api-keys>; rel=\"deprecation\"")
                .withBody("{\"items\":[],\"page\":{\"next_cursor\":null,\"limit\":25}}")));
        wm.stubFor(get(urlEqualTo("/v1/caller-identity")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withHeader("Deprecation", "true")
                .withBody("{\"organisation_id\":\"" + ORG + "\",\"principal_type\":\"service_account\",\"principal_id\":\"" + ORG + "\","
                        + "\"access_key_id\":null,\"roles\":[],\"permissions\":[]}")));
        try {
            try (DbaasClient db = client()) {
                ListDatabasesResponse r = db.listDatabases();
                assertEquals("Thu, 01 Jul 2027 00:00:00 GMT", r.responseMetadata().deprecation().orElseThrow().sunset());
                db.listDatabases();
                db.listDatabases();
                GetCallerIdentityResponse me = db.getCallerIdentity();
                assertEquals("service_account", me.principalTypeAsString());
                assertNull(me.accessKeyId());
                db.getCallerIdentity();
            }
            try (DbaasClient another = client()) {
                another.listDatabases();
            }
            List<String> msgs = app.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
            assertEquals(List.of(
                    "Corra DBaaS ListDatabases: Corra marks this call deprecated (sunset Thu, 01 Jul 2027 00:00:00 GMT); "
                            + "see https://ng-dbaas-console.corra.timefiber.co/docs/guides/api-keys",
                    "Corra DBaaS GetCallerIdentity: Corra marks this call deprecated",
                    "Corra DBaaS ListDatabases: Corra marks this call deprecated (sunset Thu, 01 Jul 2027 00:00:00 GMT); "
                            + "see https://ng-dbaas-console.corra.timefiber.co/docs/guides/api-keys"), msgs);
            assertTrue(app.list.stream().allMatch(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN));
            assertTrue(msgs.stream().noneMatch(m -> m.contains("tok-db-secret-value") || m.contains("s3cret")));
        } finally {
            log.detachAppender(app);
        }
    }

    @Test
    void sequencePaginatorFollowsTheLastSeq() {
        String path = "/v1/operations/op-1/events";
        wm.stubFor(get(urlPathEqualTo(path)).withQueryParam("after_seq", equalTo("2")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"seq\":3,\"operation_id\":\"op-1\",\"type\":\"stage\"}],\"has_more\":false}")));
        wm.stubFor(get(urlPathEqualTo(path)).atPriority(5)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"seq\":1,\"operation_id\":\"op-1\"},{\"seq\":2,\"operation_id\":\"op-1\"}],\"has_more\":true}")));
        try (DbaasClient db = client()) {
            List<Long> seqs = db.listOperationEventsPaginator(r -> r.operationId("op-1").limit(2)).items().stream()
                    .map(OperationEvent::seq).collect(Collectors.toList());
            assertEquals(List.of(1L, 2L, 3L), seqs);
        }
        wm.verify(2, getRequestedFor(urlPathEqualTo(path)));
    }

    @Test
    void generatedWaiters() {
        wm.stubFor(get(urlEqualTo("/v1/databases/db-1")).inScenario("d").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"id\":\"db-1\",\"status\":\"provisioning\"}"))
                .willSetStateTo("up"));
        wm.stubFor(get(urlEqualTo("/v1/databases/db-1")).inScenario("d").whenScenarioStateIs("up")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"id\":\"db-1\",\"status\":\"available\"}")));
        wm.stubFor(get(urlEqualTo("/v1/databases/db-2")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"db-2\",\"status\":\"failed\"}")));
        wm.stubFor(get(urlEqualTo("/v1/approvals/ap-1")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"ap-1\",\"status\":\"executing\"}")));
        try (DbaasClient db = client()) {
            assertEquals(2, db.waiter().waitUntilDatabaseAvailable(r -> r.databaseId("db-1"), c -> c.delay(Duration.ofMillis(1)))
                    .attemptsExecuted());
            // The contract's poll interval and longest wait are the defaults.
            assertEquals(Duration.ofSeconds(15), co.timefiber.corra.services.dbaas.waiters.DbaasWaiter.DATABASE_AVAILABLE_POLL_INTERVAL);
            assertEquals(Duration.ofSeconds(7200), co.timefiber.corra.services.dbaas.waiters.DbaasWaiter.DATABASE_AVAILABLE_MAX_WAIT);
            assertEquals(Duration.ofSeconds(30), co.timefiber.corra.services.dbaas.waiters.DbaasWaiter.APPROVAL_DECIDED_POLL_INTERVAL);
            WaiterFailureException e = assertThrows(WaiterFailureException.class,
                    () -> db.waiter().waitUntilDatabaseAvailable(r -> r.databaseId("db-2")));
            assertTrue(e.getMessage().contains("failed"), e.getMessage());
            assertEquals("executing", db.waiter().waitUntilApprovalDecided(r -> r.approvalId("ap-1")).matched().response()
                    .orElseThrow().statusAsString());
        }
    }

    @Test
    void generatedWaiterStatesExistInTheContract() throws Exception {
        JsonNode c = Conformance.contract("corra-dbaas-2026-12-16.yaml");
        int n = 0;
        for (JsonNode pathItem : c.path("paths")) {
            for (JsonNode op : pathItem) {
                for (JsonNode w : op.path("x-corra-waiters")) {
                    String[] schema = w.path("status_schema").asText().split("\\.", 2);
                    java.util.Set<String> allowed = schema.length == 2 ? Conformance.states(c, schema[0], schema[1]) : enumOf(c, schema[0]);
                    List<String> used = new ArrayList<>();
                    w.path("success").forEach(v -> used.add(v.asText()));
                    w.path("failure").forEach(v -> used.add(v.asText()));
                    Conformance.assertStatesExist(allowed, used);
                    // The generated waiter exists under the contract's name.
                    assertTrue(java.util.Arrays.stream(co.timefiber.corra.services.dbaas.waiters.DbaasWaiter.class.getMethods())
                            .anyMatch(m -> m.getName().equals("waitUntil" + w.path("name").asText())), w.path("name").asText());
                    n++;
                }
            }
        }
        assertEquals(7, n);
    }

    static java.util.Set<String> enumOf(JsonNode c, String schema) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        c.path("components").path("schemas").path(schema).path("enum").forEach(v -> out.add(v.asText()));
        return out;
    }

    @Test
    void exceptionNamesMatchTheCanonicalTable() throws Exception {
        Conformance.assertExceptionNames("dbaas", DbaasExceptionFactory.codes(), DbaasException.class);
        assertTrue(ConflictException.class.isAssignableFrom(CodeConflictException.class));
        assertTrue(ResourceNotFoundException.class.isAssignableFrom(SecretAlreadyRetrievedException.class));
    }

    @Test
    void generatedCodeIsTenantNeutral() throws Exception {
        Conformance.assertTenantNeutral();
    }

    // ------------------------------------------------------------------ sealed delivery

    static final String DELIVERY = "/v1/databases/" + DB + "/users/reporting_ro/credential-delivery";

    DatabaseUserPasswordDelivery deliver(DbaasClient db) {
        return db.deliverDatabaseUserCredentialPassword(r -> r.databaseId(DB).username("reporting_ro").purpose("Nightly export"));
    }

    @Test
    void sealedDeliveryRoundTrip() throws Exception {
        SealingTransformer.mode = SealingTransformer.Mode.GOOD;
        wm.stubFor(post(urlEqualTo(DELIVERY)).willReturn(aResponse().withTransformers(SealingTransformer.NAME)));
        try (DbaasClient db = client()) {
            DatabaseUserPasswordDelivery d = deliver(db);
            assertFalse(d.approvalRequired());
            assertEquals(SealingTransformer.PASSWORD, d.password().value());
            assertEquals(Integer.valueOf(3), d.credentialVersion());
            assertEquals(SealingTransformer.BIND, d.corraBind());
            assertFalse(d.toString().contains(SealingTransformer.PASSWORD), d.toString());
            assertFalse(d.password().toString().contains(SealingTransformer.PASSWORD));
            assertTrue(CredentialDelivery.builder().sealedValue("eyJ.a.b.c.d").build().toString().contains("redacted"));
        }
        LoggedRequest sent = wm.findAll(postRequestedFor(urlEqualTo(DELIVERY))).get(0);
        JsonNode body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(sent.getBodyAsString());
        assertEquals("Nightly export", body.path("purpose").asText());
        JsonNode jwk = body.path("recipient_key");
        assertEquals("EC", jwk.path("kty").asText());
        assertEquals("P-256", jwk.path("crv").asText());
        assertEquals("ECDH-ES+A256KW", jwk.path("alg").asText());
        assertTrue(jwk.path("x").asText().matches("^[A-Za-z0-9_-]{43}$"));
        assertTrue(jwk.path("y").asText().matches("^[A-Za-z0-9_-]{43}$"));
        assertFalse(jwk.has("d"), "never the private key");
        assertTrue(sent.getHeader("Idempotency-Key").matches("[0-9a-f-]{36}"));
    }

    @Test
    void aFreshKeyPairPerCall() throws Exception {
        SealingTransformer.mode = SealingTransformer.Mode.GOOD;
        wm.stubFor(post(urlEqualTo(DELIVERY)).willReturn(aResponse().withTransformers(SealingTransformer.NAME)));
        try (DbaasClient db = client()) {
            deliver(db);
            deliver(db);
        }
        List<LoggedRequest> sent = wm.findAll(postRequestedFor(urlEqualTo(DELIVERY)));
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        assertTrue(!m.readTree(sent.get(0).getBodyAsString()).path("recipient_key").path("x").equals(
                m.readTree(sent.get(1).getBodyAsString()).path("recipient_key").path("x")));
    }

    @Test
    void tamperedDeliveriesAreRefused() {
        wm.stubFor(post(urlEqualTo(DELIVERY)).willReturn(aResponse().withTransformers(SealingTransformer.NAME)));
        try (DbaasClient db = client()) {
            for (SealingTransformer.Mode mode : new SealingTransformer.Mode[] {SealingTransformer.Mode.BIND_MISMATCH,
                SealingTransformer.Mode.OTHER_KEY, SealingTransformer.Mode.BAD_TAG}) {
                SealingTransformer.mode = mode;
                CorraClientException e = assertThrows(CorraClientException.class, () -> deliver(db), mode.toString());
                assertFalse(e.getMessage().contains(SealingTransformer.PASSWORD));
                if (mode == SealingTransformer.Mode.BIND_MISMATCH) {
                    assertTrue(e.getMessage().contains("corra_bind"), e.getMessage());
                }
            }
        } finally {
            SealingTransformer.mode = SealingTransformer.Mode.GOOD;
        }
    }

    @Test
    void approvalRequiredAndAlreadyRetrieved() {
        wm.stubFor(post(urlEqualTo(DELIVERY)).inScenario("a").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"pending_approval\",\"resource\":{\"type\":\"database_user\",\"id\":\"u-1\"},"
                                + "\"approval_request\":{\"id\":\"9b1d2c3e-4f50-4a6b-8c7d-0e1f2a3b4c5d\",\"status\":\"pending\"}}"))
                .willSetStateTo("gone"));
        wm.stubFor(post(urlEqualTo(DELIVERY)).inScenario("a").whenScenarioStateIs("gone")
                .willReturn(aResponse().withStatus(410).withHeader("Content-Type", PROBLEM)
                        .withBody(problem(410, "secret_already_retrieved", ""))));
        try (DbaasClient db = client()) {
            DatabaseUserPasswordDelivery d = deliver(db);
            assertTrue(d.approvalRequired());
            assertNull(d.password());
            assertEquals("9b1d2c3e-4f50-4a6b-8c7d-0e1f2a3b4c5d", d.approvalRequestId());
            assertThrows(SecretAlreadyRetrievedException.class, () -> deliver(db));
        }
    }

    @Test
    void aCallerKeyIsRefused() {
        try (DbaasClient db = client()) {
            assertThrows(CorraClientException.class, () -> db.deliverDatabaseUserCredentialPassword(r -> r.databaseId(DB)
                    .username("reporting_ro").purpose("x").recipientKey(k -> k.kty("EC").crv("P-256").x("a").y("b"))));
        }
    }
}
