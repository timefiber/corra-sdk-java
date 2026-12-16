package co.timefiber.corra.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.SystemSettings;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WarehouseMcpConfigurationTest {
    @TempDir
    Path home;

    SystemSettings settings(Map<String, String> env) {
        return SystemSettings.of(env, Map.of(), home);
    }

    @Test
    void readsTheEnvironment() {
        Map<String, String> env = new HashMap<>();
        env.put("CORRA_MCP_WAREHOUSE_URL", "https://warehouse-mcp.example.com/mcp");
        env.put("CORRA_MCP_WAREHOUSE_CLIENT_ID", "wid_01EXAMPLE");
        env.put("CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE", "~/keys/workload.pem");
        env.put("CORRA_MCP_WAREHOUSE_SIGNING_ALGORITHM", "ES256");
        env.put("CORRA_MCP_WAREHOUSE_SCOPE", "warehouse:metrics warehouse:sql");
        env.put("CORRA_READ_TIMEOUT", "45");
        WarehouseMcpConfiguration c = WarehouseMcpConfiguration.builder().systemSettings(settings(env)).build();
        assertEquals(URI.create("https://warehouse-mcp.example.com/mcp"), c.endpoint());
        assertEquals("wid_01EXAMPLE", c.clientId());
        assertEquals(home.resolve("keys/workload.pem"), c.privateKeyFile());
        assertEquals("ES256", c.signingAlgorithm());
        assertEquals("warehouse:metrics warehouse:sql", c.scope());
        assertEquals(Duration.ofSeconds(45), c.readTimeout());
        assertFalse(c.usesMutualTls());
    }

    @Test
    void readsTheProfileAndCodeWins() throws Exception {
        Path cfg = home.resolve(".corra/config");
        Files.createDirectories(cfg.getParent());
        Files.writeString(cfg, "[profile workload]\nmcp_warehouse_url = https://warehouse-mcp.example.com/mcp\n"
                + "mcp_warehouse_client_id = wid_01PROFILE\nmcp_warehouse_client_cert_file = /etc/workload/cert.pem\n"
                + "mcp_warehouse_client_cert_key_file = /etc/workload/key.pem\nmcp_capabilities_url = https://cap.example.com/mcp\n");
        Map<String, String> env = Map.of("CORRA_PROFILE", "workload");
        WarehouseMcpConfiguration c = WarehouseMcpConfiguration.builder().systemSettings(settings(env)).build();
        assertEquals("wid_01PROFILE", c.clientId());
        assertTrue(c.usesMutualTls());
        assertNull(c.privateKeyFile());
        assertEquals("wid_01CODE", WarehouseMcpConfiguration.builder().clientId("wid_01CODE").systemSettings(settings(env)).build().clientId());
        assertEquals(URI.create("https://cap.example.com/mcp"), CapabilitiesMcp.serverUrlFromEnvironment(settings(env)));
    }

    @Test
    void namesWhatIsMissing() {
        CorraClientException e = assertThrows(CorraClientException.class,
                () -> WarehouseMcpConfiguration.builder().systemSettings(settings(Map.of())).build());
        assertTrue(e.getMessage().contains("CORRA_MCP_WAREHOUSE_URL"));
        e = assertThrows(CorraClientException.class, () -> WarehouseMcpConfiguration.builder()
                .endpoint(URI.create("https://warehouse-mcp.example.com/mcp")).systemSettings(settings(Map.of())).build());
        assertTrue(e.getMessage().contains("CORRA_MCP_WAREHOUSE_CLIENT_ID"));
        e = assertThrows(CorraClientException.class, () -> WarehouseMcpConfiguration.builder()
                .endpoint(URI.create("https://warehouse-mcp.example.com/mcp")).clientId("wid_1").systemSettings(settings(Map.of())).build());
        assertTrue(e.getMessage().contains("CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE"));
        e = assertThrows(CorraClientException.class, () -> WarehouseMcpConfiguration.builder()
                .endpoint(URI.create("ftp://warehouse-mcp.example.com/mcp")).systemSettings(settings(Map.of())).build());
        assertTrue(e.getMessage().contains("https"));
    }
}
