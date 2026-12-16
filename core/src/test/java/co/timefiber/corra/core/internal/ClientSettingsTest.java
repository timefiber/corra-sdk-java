package co.timefiber.corra.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.timefiber.corra.core.exception.CorraClientException;
import java.net.Proxy;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientSettingsTest {
    @TempDir
    Path home;

    private final Map<String, String> env = new HashMap<>();

    private ClientSettings settings(String product) {
        return new ClientSettings(SystemSettings.of(env, new HashMap<>(), home), product);
    }

    private void config(String text) throws Exception {
        Files.createDirectories(home.resolve(".corra"));
        Files.write(home.resolve(".corra/config"), text.getBytes());
    }

    @Test
    void perProductSectionThenProfileThenEnvironmentFirst() throws Exception {
        config("[default]\nregion = ng\nmax_attempts = 4\nread_timeout = 30\ndatawarehouse =\n    max_attempts = 8\n"
                + "    read_timeout = 120\n\n[profile uploads]\nregion = stg\n");
        assertEquals("ng", settings("datawarehouse").region());
        assertEquals(Integer.valueOf(8), settings("datawarehouse").maxAttempts());
        assertEquals(Duration.ofSeconds(120), settings("datawarehouse").readTimeout());
        assertEquals(Integer.valueOf(4), settings("dbaas").maxAttempts());
        env.put("CORRA_MAX_ATTEMPTS", "2");
        assertEquals(Integer.valueOf(2), settings("datawarehouse").maxAttempts());
        env.put("CORRA_PROFILE", "uploads");
        assertEquals("stg", settings("datawarehouse").region());
    }

    @Test
    void productEndpointBeforeTheGenericOne() throws Exception {
        env.put("CORRA_ENDPOINT_URL", "https://generic.example.internal");
        assertEquals(URI.create("https://generic.example.internal"), settings("dbaas").endpoint());
        env.put("CORRA_ENDPOINT_URL_DBAAS", "https://dbaas.example.internal");
        assertEquals(URI.create("https://dbaas.example.internal"), settings("dbaas").endpoint());
        assertNull(settings("dbaas").tokenEndpoint());
    }

    @Test
    void badNumbersAreClearErrors() {
        env.put("CORRA_MAX_ATTEMPTS", "many");
        assertThrows(CorraClientException.class, () -> settings("dbaas").maxAttempts());
        env.put("CORRA_CONNECT_TIMEOUT", "-1");
        assertThrows(CorraClientException.class, () -> settings("dbaas").connectTimeout());
    }

    @Test
    void httpsProxyWithNoProxyExceptions() {
        env.put("HTTPS_PROXY", "http://proxy.example.internal:3128");
        env.put("NO_PROXY", "localhost,.internal.example, 10.0.0.1");
        java.net.ProxySelector ps = settings("datawarehouse").proxySelector();
        assertEquals(Proxy.Type.HTTP, ps.select(URI.create("https://ng-console.corra.timefiber.co/x")).get(0).type());
        assertEquals(Proxy.NO_PROXY, ps.select(URI.create("https://db.internal.example/x")).get(0));
        assertEquals(Proxy.NO_PROXY, ps.select(URI.create("http://localhost:8080/x")).get(0));
    }

    @Test
    void caBundleAddsToTheJvmTrustStore() throws Exception {
        Path pem = Paths.get(getClass().getResource("/test-ca.pem").toURI());
        env.put("CORRA_CA_BUNDLE", pem.toString());
        assertNotNull(ClientSettings.sslContextWith(settings("dbaas").caBundle()));
        Path notPem = home.resolve("x.pem");
        Files.write(notPem, "not a certificate".getBytes());
        assertThrows(CorraClientException.class, () -> ClientSettings.sslContextWith(notPem));
    }
}
