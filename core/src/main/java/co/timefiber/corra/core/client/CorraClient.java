package co.timefiber.corra.core.client;

/**
 * A Corra product client. Clients are thread-safe and hold an HTTP connection pool and a cached
 * token: create one per product, reuse it, and close it when your application stops.
 */
public interface CorraClient extends AutoCloseable {
    /** @return the product's key, for example "datawarehouse" */
    String serviceName();

    /** Releases the client's resources. */
    @Override
    void close();
}
