package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The generated catalogue constants, the copied contract and the typed client stay in step. */
class WarehouseMcpToolsTest {
    static final Path CONTRACTS = Paths.get(System.getProperty("corra.contractsDir"));

    @Test
    void theCopiedContractIsTheOneRecordedInSources() throws Exception {
        byte[] bytes = Files.readAllBytes(CONTRACTS.resolve(WarehouseMcpTools.CONTRACT));
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        assertEquals(sha, WarehouseMcpTools.CONTRACT_SHA256);
        String sources = Files.readString(CONTRACTS.resolve("SOURCES.md"));
        assertTrue(sources.contains("| " + WarehouseMcpTools.CONTRACT + " |") && sources.contains(sha), "SOURCES.md records the file and its sha256");
    }

    @Test
    void constantsMatchTheContract() throws Exception {
        JsonNode root = FakeWarehouseMcp.JSON.readTree(CONTRACTS.resolve(WarehouseMcpTools.CONTRACT).toFile());
        List<String> tools = new ArrayList<>();
        root.path("tools").forEach(t -> tools.add(t.path("name").asText()));
        assertEquals(tools, WarehouseMcpTools.TOOLS);
        List<String> args = new ArrayList<>();
        root.path("tools").path(3).path("inputSchema").path("properties").fieldNames().forEachRemaining(args::add);
        assertEquals("query_metric", WarehouseMcpTools.QUERY_METRIC);
        assertEquals(args, WarehouseMcpTools.QueryMetricArgs.ALL);
        assertEquals(List.of("metric_id", "time_range"), WarehouseMcpTools.QueryMetricArgs.REQUIRED);
        assertEquals(List.of("warehouse://metrics", "warehouse://datasets"), WarehouseMcpTools.RESOURCES);
        assertEquals("warehouse://metrics/{metric_id}", WarehouseMcpTools.RESOURCE_TEMPLATE_METRIC);
        assertEquals(List.of("metric_trend", "compare_periods"), WarehouseMcpTools.PROMPTS);
        assertEquals(List.of("metric_id", "grain", "start", "end"), WarehouseMcpTools.MetricTrendPromptArgs.REQUIRED);
        assertEquals(root.path("protocol").asText(), WarehouseMcpTools.PROTOCOL);
    }

    @Test
    void everyToolHasATypedMethod() {
        List<String> methods = Arrays.stream(CorraWarehouseMcp.class.getMethods()).map(Method::getName).collect(Collectors.toList());
        for (String tool : WarehouseMcpTools.TOOLS) {
            String camel = Arrays.stream(tool.split("_")).map(w -> w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1))
                    .collect(Collectors.joining());
            camel = camel.substring(0, 1).toLowerCase(Locale.ROOT) + camel.substring(1);
            assertTrue(methods.contains(camel), "CorraWarehouseMcp." + camel + " for " + tool);
        }
    }
}
