package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ResourceNotFoundException;
import co.timefiber.corra.mcp.exception.InvalidClientException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** list_datasets and query_metric through the official MCP Java SDK client against the in-process fake. */
class CorraWarehouseMcpEndToEndTest {
    FakeWarehouseMcp fake;

    @BeforeEach
    void start() throws Exception {
        fake = new FakeWarehouseMcp("RS256");
    }

    @AfterEach
    void stop() {
        fake.close();
    }

    CorraWarehouseMcp client() {
        return CorraWarehouseMcp.builder().configuration(fake.config().build()).requestTimeout(Duration.ofSeconds(20)).sleeper(d -> { })
                .build();
    }

    @Test
    void listDatasetsAndQueryAMetricThroughTheSdk() {
        try (CorraWarehouseMcp w = client()) {
            WarehouseMcpResult datasets = w.listDatasets();
            assertEquals("list_datasets", datasets.tool());
            assertEquals("ds_0123456789abcdef", datasets.document().path("datasets").path(0).path("id").asText());
            assertTrue(datasets.untrustedText().contains("tenant data"));

            WarehouseMcpResult r = w.queryMetric(QueryMetricRequest.builder().metricId("loan_disbursements")
                    .timeRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-10-31")).grain("month")
                    .filters(MetricFilter.in("branch", "north", "south")).build(), Duration.ofMinutes(1));
            assertEquals("succeeded", r.jobStatus());
            assertEquals("912804117.50", r.rows().path(0).path(1).asText());
            assertEquals(2, fake.jobPolls.get());

            JsonNode catalogue = w.readResource(WarehouseMcpTools.RESOURCE_METRICS);
            assertEquals("loan_disbursements", catalogue.path("metrics").path(0).path("id").asText());
            assertThrows(ResourceNotFoundException.class, () -> w.readResource("warehouse://metrics/unknown"));
        }
        assertEquals(1, fake.tokenCount.get(), "one token for the whole session");
        assertTrue(fake.mcpMethods.contains("initialize"));
    }

    @Test
    void aRefusedTokenIsRenewedAndTheCallReplayedOnce() {
        try (CorraWarehouseMcp w = client()) {
            w.listDatasets();
            fake.unauthorizedOnce = "at-1";
            assertEquals("list_datasets", w.listDatasets().tool());
            assertEquals(2, fake.tokenCount.get());
        }
    }

    @Test
    void aDenialIsTheSdksAccessDenied() {
        try (CorraWarehouseMcp w = client()) {
            CorraServiceException e = assertThrows(AccessDeniedException.class, () -> w.queryMetric(QueryMetricRequest.builder()
                    .metricId("restricted_metric").timeRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-31")).build()));
            assertEquals("metric_out_of_scope", e.errorCode());
            assertEquals("dny_1", e.details().get("deny_event_id"));
            assertInstanceOf(AccessDeniedException.class, assertThrows(CorraServiceException.class, () -> w.runValidatedSql("select 1", null)));
        }
    }

    @Test
    void aRefusedCredentialSurfacesAsInvalidClient() throws Exception {
        WarehouseMcpConfiguration c = fake.config().privateKeyPem(FakeWarehouseMcp.pem(FakeWarehouseMcp.keyPair("RS256"))).build();
        InvalidClientException e = assertThrows(InvalidClientException.class,
                () -> CorraWarehouseMcp.builder().configuration(c).requestTimeout(Duration.ofSeconds(20)).build());
        assertEquals("invalid_client", e.errorCode());
    }
}
