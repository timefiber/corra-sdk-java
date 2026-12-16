package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraServiceException;
import java.util.function.Function;

/** What the runtime needs to know about one Corra product (generated per product). */
public final class ServiceMetadata {
    private final String serviceKey;
    private final String serviceName;
    private final String resource;
    private final String endpointTemplate;
    private final String tokenEndpointTemplate;
    private final String apiVersion;
    private final Function<CorraServiceException.Builder, CorraServiceException> exceptionFactory;

    /**
     * @param serviceKey e.g. "datawarehouse"
     * @param serviceName e.g. "Corra Data Warehouse"
     * @param resource the token resource, e.g. "urn:corra:api:datawarehouse"
     * @param endpointTemplate the API base with {cell}
     * @param tokenEndpointTemplate the token endpoint with {cell}
     * @param apiVersion the contract version, e.g. "2026-12-16"
     * @param exceptionFactory builds the product's exception for an error code
     */
    public ServiceMetadata(String serviceKey, String serviceName, String resource, String endpointTemplate,
            String tokenEndpointTemplate, String apiVersion,
            Function<CorraServiceException.Builder, CorraServiceException> exceptionFactory) {
        this.serviceKey = serviceKey;
        this.serviceName = serviceName;
        this.resource = resource;
        this.endpointTemplate = endpointTemplate;
        this.tokenEndpointTemplate = tokenEndpointTemplate;
        this.apiVersion = apiVersion;
        this.exceptionFactory = exceptionFactory;
    }

    /** @return the product key */
    public String serviceKey() { return serviceKey; }
    /** @return the product name */
    public String serviceName() { return serviceName; }
    /** @return the token resource */
    public String resource() { return resource; }
    /** @return the endpoint template */
    public String endpointTemplate() { return endpointTemplate; }
    /** @return the token endpoint template */
    public String tokenEndpointTemplate() { return tokenEndpointTemplate; }
    /** @return the contract version */
    public String apiVersion() { return apiVersion; }
    /** @return the exception factory */
    public Function<CorraServiceException.Builder, CorraServiceException> exceptionFactory() { return exceptionFactory; }
}
