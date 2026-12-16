package co.timefiber.corra.services.datawarehouse;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.internal.SystemSettings;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.net.URI;
import java.nio.file.Paths;
import java.util.Collections;

/** Builds clients against WireMock, isolated from the machine's environment and ~/.corra. */
public final class TestSupport {
    public static final String KEY_ID = "CAKQ2D7N4V6X2Z3B5C7H";
    public static final String SECRET = "test-secret-access-key-0123456789abcdefg";

    private TestSupport() {
    }

    public static void stubToken(WireMockExtension wm, String token) {
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":900}")));
    }

    public static DataWarehouseClientBuilder builder(WireMockExtension wm) {
        return (DataWarehouseClientBuilder) DataWarehouseClient.builder()
                .endpointOverride(URI.create(wm.baseUrl() + "/api/public"))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create(KEY_ID, SECRET)));
    }

    @SuppressWarnings("unchecked")
    public static DataWarehouseClient client(WireMockExtension wm) {
        co.timefiber.corra.core.internal.BaseClientBuilder<DataWarehouseClientBuilder, DataWarehouseClient> b =
                (co.timefiber.corra.core.internal.BaseClientBuilder<DataWarehouseClientBuilder, DataWarehouseClient>) builder(wm);
        b.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        b.sleeper(d -> { });
        return b.build();
    }
}
