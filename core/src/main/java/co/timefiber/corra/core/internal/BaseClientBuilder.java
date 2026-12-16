package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.Cell;
import co.timefiber.corra.core.auth.ClientCredentialsTokenProvider;
import co.timefiber.corra.core.auth.CorraCredentialsProvider;
import co.timefiber.corra.core.auth.DefaultCredentialsProvider;
import co.timefiber.corra.core.client.ClientOverrideConfiguration;
import co.timefiber.corra.core.client.CorraClientBuilder;
import co.timefiber.corra.core.exception.CorraClientException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The shared part of every generated client builder: resolves the cell, endpoints, credentials and
 * HTTP client into a {@link ClientRuntime}.
 *
 * @param <B> the builder type
 * @param <C> the client type
 */
public abstract class BaseClientBuilder<B extends CorraClientBuilder<B, C>, C> implements CorraClientBuilder<B, C> {
    private Cell cell;
    private URI endpoint;
    private URI tokenEndpoint;
    private CorraCredentialsProvider credentialsProvider;
    private String scope;
    private ClientOverrideConfiguration config = ClientOverrideConfiguration.builder().build();
    private HttpClient httpClient;
    private Duration connectionTimeout;
    private SystemSettings settings = SystemSettings.system();
    private Sleeper sleeper = Sleeper.SYSTEM;
    private final Map<String, String> clientSettings = new HashMap<>();

    /** For generated builders. */
    protected BaseClientBuilder() {
    }

    @SuppressWarnings("unchecked")
    private B self() {
        return (B) this;
    }

    @Override
    public B cell(Cell v) { this.cell = v; return self(); }

    @Override
    public B endpointOverride(URI v) { this.endpoint = v; return self(); }

    @Override
    public B tokenEndpointOverride(URI v) { this.tokenEndpoint = v; return self(); }

    @Override
    public B credentialsProvider(CorraCredentialsProvider v) { this.credentialsProvider = v; return self(); }

    @Override
    public B scope(String v) { this.scope = v; return self(); }

    @Override
    public B overrideConfiguration(ClientOverrideConfiguration v) {
        this.config = Objects.requireNonNull(v, "configuration");
        return self();
    }

    @Override
    public B overrideConfiguration(Consumer<ClientOverrideConfiguration.Builder> c) {
        ClientOverrideConfiguration.Builder b = config.toBuilder();
        c.accept(b);
        this.config = b.build();
        return self();
    }

    @Override
    public B httpClient(HttpClient v) { this.httpClient = v; return self(); }

    @Override
    public B connectionTimeout(Duration v) { this.connectionTimeout = Objects.requireNonNull(v); return self(); }

    /**
     * For tests: read environment variables, system properties and the home directory from here.
     *
     * @param v the settings
     * @return this
     */
    public B systemSettings(SystemSettings v) { this.settings = Objects.requireNonNull(v); return self(); }

    /**
     * For tests: how to wait between retries.
     *
     * @param v the sleeper
     * @return this
     */
    public B sleeper(Sleeper v) { this.sleeper = Objects.requireNonNull(v); return self(); }

    /**
     * A client setting a header may default to (for example organisationId).
     *
     * @param key the setting
     * @param value the value
     */
    protected void clientSetting(String key, String value) {
        if (value == null) {
            clientSettings.remove(key);
        } else {
            clientSettings.put(key, value);
        }
    }

    /**
     * @param service the product
     * @param defaults client settings with an environment variable fallback: setting key to variable name
     * @return the runtime the generated client sends through
     */
    protected ClientRuntime buildRuntime(ServiceMetadata service, Map<String, String> defaults) {
        ClientSettings cs = new ClientSettings(settings, service.serviceKey());
        Cell c = cell;
        if (c == null) {
            String r = cs.region();
            c = r == null ? null : Cell.of(r);
        }
        URI api = endpoint != null ? endpoint : cs.endpoint();
        URI token = tokenEndpoint != null ? tokenEndpoint : cs.tokenEndpoint();
        if ((api == null || token == null) && c == null) {
            throw new CorraClientException("No Corra cell for the " + service.serviceName() + " client. Call cell(Cell.NG) on the builder, "
                    + "or set CORRA_REGION (or region in ~/.corra/config).");
        }
        if (api == null) {
            api = URI.create(service.endpointTemplate().replace("{cell}", c.id()));
        }
        if (token == null) {
            token = URI.create(service.tokenEndpointTemplate().replace("{cell}", c.id()));
        }
        if (!"https".equalsIgnoreCase(api.getScheme()) && !isLoopback(api)) {
            throw new CorraClientException("The " + service.serviceName() + " endpoint must use https: " + api);
        }
        if (!"https".equalsIgnoreCase(token.getScheme()) && !isLoopback(token)) {
            throw new CorraClientException("The Corra account token endpoint must use https: " + token);
        }
        ClientOverrideConfiguration.Builder cb = config.toBuilder();
        String mode = cs.retryMode();
        if (!mode.equals("standard") && !mode.equals("adaptive") && !mode.equals("legacy")) {
            throw new CorraClientException("retry_mode / CORRA_RETRY_MODE must be standard, adaptive or legacy, not '" + mode + "'.");
        }
        if (!config.retryPolicyIsSet()) {
            Integer attempts = cs.maxAttempts();
            if (attempts != null) {
                cb.retryPolicy(config.retryPolicy().toBuilder().maxAttempts(attempts).build());
            }
        }
        if (!config.apiCallAttemptTimeoutIsSet()) {
            Duration read = cs.readTimeout();
            if (read != null) {
                cb.apiCallAttemptTimeout(read);
            }
        }
        if (!config.enablePlannedOperationsIsSet()) {
            Boolean planned = cs.enablePlannedOperations();
            if (planned != null) {
                cb.enablePlannedOperations(planned);
            }
        }
        ClientOverrideConfiguration effective = cb.build();
        boolean owns = httpClient == null;
        HttpClient http = httpClient;
        if (owns) {
            Duration connect = connectionTimeout != null ? connectionTimeout : cs.connectTimeout();
            HttpClient.Builder hb = HttpClient.newBuilder()
                    .connectTimeout(connect != null ? connect : Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .proxy(cs.proxySelector());
            Path bundle = cs.caBundle();
            if (bundle != null) {
                hb.sslContext(ClientSettings.sslContextWith(bundle));
            }
            http = hb.build();
        }
        CorraCredentialsProvider creds = credentialsProvider != null ? credentialsProvider : DefaultCredentialsProvider.create(settings);
        String ua = SdkVersion.userAgent(service.serviceKey(), effective.applicationId());
        ClientCredentialsTokenProvider tokens = ClientCredentialsTokenProvider.builder()
                .credentialsProvider(creds)
                .tokenEndpoint(token)
                .resource(service.resource())
                .scope(scope)
                .httpClient(http)
                .retryPolicy(effective.retryPolicy())
                .userAgent(ua)
                .sleeper(sleeper)
                .build();
        Map<String, String> s = new HashMap<>();
        for (Map.Entry<String, String> d : defaults.entrySet()) {
            String v = settings.setting(null, d.getValue());
            if (v != null) {
                s.put(d.getKey(), v);
            }
        }
        s.putAll(clientSettings);
        return new ClientRuntime(service, api, tokens, http, owns, effective, s, sleeper);
    }

    private static boolean isLoopback(URI u) {
        String h = u.getHost();
        return h != null && (h.equals("localhost") || h.equals("127.0.0.1") || h.equals("[::1]") || h.equals("::1"));
    }
}
