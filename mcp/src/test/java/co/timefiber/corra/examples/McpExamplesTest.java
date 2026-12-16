package co.timefiber.corra.examples;

import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.ThrottlingException;
import co.timefiber.corra.mcp.CorraWarehouseMcp;
import co.timefiber.corra.mcp.FakeWarehouseMcpAccess;
import co.timefiber.corra.mcp.MetricFilter;
import co.timefiber.corra.mcp.QueryMetricRequest;
import co.timefiber.corra.mcp.WarehouseMcpResult;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The developer guide's Corra Warehouse MCP sample, run against the in-process fake Warehouse MCP (authorization
 * server + MCP endpoint). scripts/export-doc-snippets.py copies the region between "snippet-start" and "snippet-end"
 * into tf-corra-docs content/snippets/java/.
 */
class McpExamplesTest {
    @TempDir
    Path dir;
    FakeWarehouseMcpAccess fake;
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream realOut;

    @BeforeEach
    void start() throws Exception {
        fake = FakeWarehouseMcpAccess.start("ES256");
        Path key = dir.resolve("workload.pem");
        Files.writeString(key, fake.privateKeyPem());
        // What CORRA_MCP_WAREHOUSE_URL / _CLIENT_ID / _PRIVATE_KEY_FILE say in a deployment.
        System.setProperty("corra.mcpWarehouseUrl", fake.endpoint());
        System.setProperty("corra.mcpWarehouseClientId", fake.clientId());
        System.setProperty("corra.mcpWarehousePrivateKeyFile", key.toString());
        realOut = System.out;
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void stop() {
        System.setOut(realOut);
        System.clearProperty("corra.mcpWarehouseUrl");
        System.clearProperty("corra.mcpWarehouseClientId");
        System.clearProperty("corra.mcpWarehousePrivateKeyFile");
        fake.close();
    }

    @Test
    void warehouseMcp() {
        // snippet-start:mcp-warehouse-java
        // The workload's Audience, Client ID and private key come from CORRA_MCP_WAREHOUSE_URL,
        // CORRA_MCP_WAREHOUSE_CLIENT_ID and CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE (or ~/.corra/config).
        // The SDK discovers the token endpoint, signs a private_key_jwt assertion and renews the token.
        try (CorraWarehouseMcp warehouse = CorraWarehouseMcp.create()) {
            WarehouseMcpResult datasets = warehouse.listDatasets();
            for (JsonNode d : datasets.document().path("datasets")) {
                System.out.println(d.path("id").asText() + " " + d.path("name").asText());
            }

            // A long query answers with a job: this waits for it (polling get_query_job).
            WarehouseMcpResult trend = warehouse.queryMetric(QueryMetricRequest.builder()
                    .metricId("loan_disbursements")
                    .timeRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-10-31"))
                    .grain("month")
                    .filters(MetricFilter.in("branch", "north", "south"))
                    .build(), Duration.ofMinutes(5));
            for (JsonNode row : trend.rows()) {
                System.out.println(row);    // decimals arrive as strings, never floats
            }
            System.out.println("evidence: " + trend.evidence().path("call_id").asText());
        } catch (ThrottlingException e) {
            // budget_reached: the workload's daily query budget is used up until budget_resets_at.
            System.out.println("Budget reached; resets at " + e.details().get("budget_resets_at"));
        } catch (AccessDeniedException e) {
            // A policy refusal (a deny event the tenant sees): e.errorCode() is the reason.
            System.out.println("Refused: " + e.errorCode() + " " + e.details().get("missing_scope"));
        } catch (CorraServiceException e) {
            System.out.println(e.errorCode() + ": " + e.errorMessage());
        }
        // snippet-end:mcp-warehouse-java
        String printed = out.toString(StandardCharsets.UTF_8);
        assertTrue(printed.contains("ds_0123456789abcdef serving.loan_book"), printed);
        assertTrue(printed.contains("[\"2026-01-01\",\"912804117.50\"]"), printed);
        assertTrue(printed.contains("evidence: call_1"), printed);
    }
}
