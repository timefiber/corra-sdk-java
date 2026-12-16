package co.timefiber.corra.services.dbaas;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.internal.BaseClientBuilder;
import co.timefiber.corra.core.internal.SystemSettings;
import co.timefiber.corra.services.dbaas.model.*;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.net.URI;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DbaasClientTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final String ORG = "7d3c1a2e-0000-4000-8000-000000000001";

    @SuppressWarnings("unchecked")
    static DbaasClient client(boolean planned) {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"tok-db\",\"expires_in\":900}")));
        DbaasClientBuilder b = DbaasClient.builder()
                .endpointOverride(URI.create(wm.baseUrl()))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")))
                .organisationId(ORG)
                .overrideConfiguration(c -> c.enablePlannedOperations(planned));
        BaseClientBuilder<DbaasClientBuilder, DbaasClient> base = (BaseClientBuilder<DbaasClientBuilder, DbaasClient>) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(d -> { });
        return b.build();
    }

    @Test
    void formerlyPlannedListDatabasesNowSends() {
        // Deliberately changed: every DBaaS operation is available in contract 1.0.0-alpha.33 (was planned).
        wm.stubFor(get(urlPathEqualTo("/v1/databases")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[],\"page\":{\"next_cursor\":null,\"limit\":25}}")));
        try (DbaasClient db = client(false)) {
            assertTrue(db.listDatabases().items().isEmpty());
        }
        wm.verify(1, getRequestedFor(urlPathEqualTo("/v1/databases")));
    }

    @Test
    void organisationHeaderComesFromTheBuilder() {
        wm.stubFor(get(urlEqualTo("/v1/databases/db-1")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withHeader("Corra-Request-Id", "cr-1")
                .withBody("{\"id\":\"db-1\",\"name\":\"loans-reporting\",\"status\":\"available\"}")));
        try (DbaasClient db = client(true)) {
            GetDatabaseResponse d = db.getDatabase(r -> r.databaseId("db-1"));
            assertEquals("loans-reporting", d.name());
            assertEquals("available", d.statusAsString());
            assertEquals("cr-1", d.responseMetadata().requestId());
        }
        wm.verify(getRequestedFor(urlEqualTo("/v1/databases/db-1")).withHeader("Corra-Organisation", equalTo(ORG))
                .withHeader("Authorization", equalTo("Bearer tok-db")));
    }

    @Test
    void problemDetailsBecomeTypedExceptions() {
        wm.stubFor(get(urlEqualTo("/v1/databases/db-x")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"urn:corra:dbaas:problem:not_found\",\"title\":\"Not found\",\"status\":404,"
                        + "\"code\":\"not_found\",\"detail\":\"No such database\",\"request_id\":\"cr-404\"}")));
        try (DbaasClient db = client(true)) {
            NotFoundException e = assertThrows(NotFoundException.class, () -> db.getDatabase(r -> r.databaseId("db-x")));
            assertTrue(e instanceof co.timefiber.corra.core.exception.ResourceNotFoundException);
            assertEquals("not_found", e.errorCode());
            assertEquals("cr-404", e.requestId());
            assertEquals("No such database", e.errorMessage());
        }
    }

    @Test
    void listPaginatorFollowsPageNextCursor() {
        wm.stubFor(get(urlPathEqualTo("/v1/databases")).withQueryParam("cursor", equalTo("c2")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"db-3\",\"name\":\"c\"}],\"page\":{\"next_cursor\":null,\"limit\":2}}")));
        wm.stubFor(get(urlPathEqualTo("/v1/databases")).atPriority(5)
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"db-1\",\"name\":\"a\"},{\"id\":\"db-2\",\"name\":\"b\"}],"
                                + "\"page\":{\"next_cursor\":\"c2\",\"limit\":2}}")));
        try (DbaasClient db = client(true)) {
            List<String> ids = db.listDatabasesPaginator(r -> r.limit(2)).items().stream().map(DatabaseSummary::id)
                    .collect(Collectors.toList());
            assertEquals(List.of("db-1", "db-2", "db-3"), ids);
        }
    }

    @Test
    void operationWaiterEndsOnSuccess() {
        wm.stubFor(get(urlEqualTo("/v1/operations/op-1")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"op-1\",\"status\":\"succeeded\"}")));
        try (DbaasClient db = client(true)) {
            GetOperationResponse op = db.waiter().waitUntilOperationCompleted(r -> r.operationId("op-1"), c -> c.delay(Duration.ofMillis(1)))
                    .matched().response().orElseThrow();
            assertEquals("succeeded", op.statusAsString());
        }
    }
}
