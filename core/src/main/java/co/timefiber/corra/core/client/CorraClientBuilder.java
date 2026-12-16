package co.timefiber.corra.core.client;

import co.timefiber.corra.core.Cell;
import co.timefiber.corra.core.auth.CorraCredentialsProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Consumer;

/**
 * The settings every Corra client builder has.
 *
 * @param <B> the builder type
 * @param <C> the client type
 */
public interface CorraClientBuilder<B extends CorraClientBuilder<B, C>, C> {
    /**
     * The Corra cell. Default: the {@code corra.region} system property, else {@code CORRA_REGION},
     * else the {@code region} of the profile in {@code ~/.corra/config}.
     *
     * @param cell the cell, for example {@link Cell#NG}
     * @return this
     */
    B cell(Cell cell);

    /**
     * The product's API base URL, instead of the cell's (also {@code CORRA_ENDPOINT_URL_<PRODUCT>}).
     *
     * @param endpoint the URL
     * @return this
     */
    B endpointOverride(URI endpoint);

    /**
     * The Corra account token endpoint, instead of the cell's (also {@code CORRA_ENDPOINT_URL_ACCOUNT}).
     *
     * @param tokenEndpoint the URL, for example {@code https://ng-id.corra.timefiber.co/oauth2/token}
     * @return this
     */
    B tokenEndpointOverride(URI tokenEndpoint);

    /**
     * Where the access key comes from. Default: {@link co.timefiber.corra.core.auth.DefaultCredentialsProvider}.
     *
     * @param provider the provider
     * @return this
     */
    B credentialsProvider(CorraCredentialsProvider provider);

    /**
     * An optional OAuth scope to narrow the client's tokens (default: everything the key holds in the product).
     *
     * @param scope space-separated scopes
     * @return this
     */
    B scope(String scope);

    /**
     * @param configuration retries, timeouts, headers, application id
     * @return this
     */
    B overrideConfiguration(ClientOverrideConfiguration configuration);

    /**
     * @param configurer changes to the default configuration
     * @return this
     */
    B overrideConfiguration(Consumer<ClientOverrideConfiguration.Builder> configurer);

    /**
     * An HTTP client to use (for a proxy, a trust store, an executor). The SDK does not close it.
     * Configure it not to follow redirects.
     *
     * @param httpClient the client
     * @return this
     */
    B httpClient(HttpClient httpClient);

    /**
     * The connection timeout of the HTTP client the SDK creates (default 10 s). Ignored with {@link #httpClient(HttpClient)}.
     *
     * @param timeout the timeout
     * @return this
     */
    B connectionTimeout(Duration timeout);

    /** @return the client */
    C build();
}
