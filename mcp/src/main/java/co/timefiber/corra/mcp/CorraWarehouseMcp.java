package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.core.internal.Json;
import co.timefiber.corra.core.internal.SdkVersion;
import co.timefiber.corra.core.internal.Sleeper;
import co.timefiber.corra.mcp.WarehouseMcpTools.CancelQueryJobArgs;
import co.timefiber.corra.mcp.WarehouseMcpTools.FindMetricsArgs;
import co.timefiber.corra.mcp.WarehouseMcpTools.GetMetricDefinitionArgs;
import co.timefiber.corra.mcp.WarehouseMcpTools.GetQueryJobArgs;
import co.timefiber.corra.mcp.WarehouseMcpTools.RunValidatedSqlArgs;
import com.fasterxml.jackson.databind.JsonNode;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A typed client for the Corra Warehouse MCP: one method per tool, on the official MCP Java SDK's
 * {@link McpSyncClient} with {@link WarehouseMcpAuthorization} (OAuth client credentials, discovery, token cache and
 * refresh). Every method returns the tool's structured result; a refusal or failure is thrown as the Corra SDK's
 * exception for it (see {@link WarehouseMcpErrors}). Thread-safe; close it when done.
 *
 * <pre>{@code
 * try (CorraWarehouseMcp warehouse = CorraWarehouseMcp.create()) {     // CORRA_MCP_WAREHOUSE_* settings
 *     WarehouseMcpResult datasets = warehouse.listDatasets();
 *     WarehouseMcpResult trend = warehouse.queryMetric(QueryMetricRequest.builder()
 *             .metricId("loan_disbursements").timeRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-10-31"))
 *             .grain("month").build(), Duration.ofMinutes(5));
 * }
 * }</pre>
 */
public final class CorraWarehouseMcp implements AutoCloseable {
    private final McpSyncClient client;
    private final WarehouseMcpAuthorization authorization;
    private final Sleeper sleeper;

    private CorraWarehouseMcp(Builder b) {
        WarehouseMcpConfiguration config = b.configuration != null ? b.configuration : b.config.build();
        this.authorization = b.tokenProvider != null ? WarehouseMcpAuthorization.create(b.tokenProvider)
                : WarehouseMcpAuthorization.create(config);
        this.sleeper = b.sleeper;
        Duration timeout = b.requestTimeout != null ? b.requestTimeout : authorization.tokenProvider().configuration().readTimeout();
        McpClient.SyncSpec spec = McpClient.sync(authorization.transport().build()).requestTimeout(timeout)
                .clientInfo(McpSchema.Implementation.builder(b.clientName, SdkVersion.VERSION).build());
        if (b.customizer != null) {
            b.customizer.accept(spec);
        }
        this.client = spec.build();
        try {
            client.initialize();
        } catch (RuntimeException e) {
            client.closeGracefully();
            throw WarehouseMcpErrors.map("initialize", e);
        }
    }

    /** @return a builder; settings left unset come from the environment and the active profile */
    public static Builder builder() {
        return new Builder();
    }

    /** @return a client configured from the environment and the active profile ({@code CORRA_MCP_WAREHOUSE_*}) */
    public static CorraWarehouseMcp create() {
        return builder().build();
    }

    /** @return the MCP SDK client underneath (prompts, listings, anything the typed methods do not cover) */
    public McpSyncClient mcpClient() {
        return client;
    }

    /** @return the authorization (its token provider, its discovered endpoint) */
    public WarehouseMcpAuthorization authorization() {
        return authorization;
    }

    /** @return {@code list_datasets}: the governed datasets this workload can see */
    public WarehouseMcpResult listDatasets() {
        return callTool(WarehouseMcpTools.LIST_DATASETS, Collections.emptyMap());
    }

    /**
     * @param search narrows by a search word (at most 100 characters), or null
     * @param limit 1-100 (default 20), or null
     * @return {@code find_metrics}: the metrics in scope
     */
    public WarehouseMcpResult findMetrics(String search, Integer limit) {
        Map<String, Object> a = new LinkedHashMap<>();
        if (search != null) {
            a.put(FindMetricsArgs.SEARCH, search);
        }
        if (limit != null) {
            a.put(FindMetricsArgs.LIMIT, limit);
        }
        return callTool(WarehouseMcpTools.FIND_METRICS, a);
    }

    /**
     * @param metricId the metric's ID
     * @return {@code get_metric_definition}: the definition, allowed filters, freshness
     */
    public WarehouseMcpResult getMetricDefinition(String metricId) {
        return callTool(WarehouseMcpTools.GET_METRIC_DEFINITION, Collections.singletonMap(GetMetricDefinitionArgs.METRIC_ID, metricId));
    }

    /**
     * Runs {@code query_metric} once. A long query answers with a job ({@link WarehouseMcpResult#isJob()}): poll it with
     * {@link #getQueryJob(String)}, or call {@link #queryMetric(QueryMetricRequest, Duration)} instead.
     *
     * @param request the query
     * @return the result, or the job
     */
    public WarehouseMcpResult queryMetric(QueryMetricRequest request) {
        return callTool(WarehouseMcpTools.QUERY_METRIC, request.toArguments());
    }

    /**
     * Runs {@code query_metric} and, when it answers with a job, polls {@code get_query_job} (waiting
     * {@code poll_after_ms} between polls) until the job ends.
     *
     * @param request the query
     * @param maxWait how long to wait for a job at most
     * @return the finished result
     * @throws WaiterFailureException if the job is still running after {@code maxWait}
     * @throws CorraServiceException if the job failed or was cancelled
     */
    public WarehouseMcpResult queryMetric(QueryMetricRequest request, Duration maxWait) {
        WarehouseMcpResult r = queryMetric(request);
        Instant deadline = Instant.now().plus(maxWait);
        while (r.isJob() && "running".equals(r.jobStatus())) {
            if (!Instant.now().isBefore(deadline)) {
                throw new WaiterFailureException("Query job " + r.jobId() + " is still running after " + maxWait
                        + ": collect it later with getQueryJob.", r);
            }
            Long ms = r.pollAfterMillis();
            sleeper.sleep(Duration.ofMillis(ms == null ? 1000 : Math.max(0, ms)));
            r = getQueryJob(r.jobId());
        }
        if (r.isJob() && !"succeeded".equals(r.jobStatus())) {
            JsonNode err = r.document().path("job").path("error");
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("failed", true);
            doc.put("code", err.path("code").asText("cancelled".equals(r.jobStatus()) ? "QUERY_JOB_CANCELLED" : "QUERY_JOB_FAILED"));
            doc.put("message", err.path("message").asText("Query job " + r.jobId() + " " + r.jobStatus() + "."));
            doc.put("job", Json.mapper().convertValue(r.document().path("job"), Map.class));
            throw WarehouseMcpErrors.toolError(WarehouseMcpTools.QUERY_METRIC, McpSchema.CallToolResult.builder(Collections.emptyList())
                    .isError(true).structuredContent(doc).build());
        }
        return r;
    }

    /**
     * @param jobId the job's ID
     * @return {@code get_query_job}: the job, or (succeeded) the full result
     */
    public WarehouseMcpResult getQueryJob(String jobId) {
        return callTool(WarehouseMcpTools.GET_QUERY_JOB, Collections.singletonMap(GetQueryJobArgs.JOB_ID, jobId));
    }

    /**
     * @param jobId the job's ID
     * @return {@code cancel_query_job}: the job with its resulting status
     */
    public WarehouseMcpResult cancelQueryJob(String jobId) {
        return callTool(WarehouseMcpTools.CANCEL_QUERY_JOB, Collections.singletonMap(CancelQueryJobArgs.JOB_ID, jobId));
    }

    /**
     * {@code run_validated_sql}: only for a workload with a Timefiber policy exception and a token with
     * {@code warehouse:sql} (set the scope {@code warehouse:metrics warehouse:sql}).
     *
     * @param sql one read-only SELECT
     * @param limit 1-5000 rows, or null
     * @return the result
     */
    public WarehouseMcpResult runValidatedSql(String sql, Integer limit) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(RunValidatedSqlArgs.SQL, sql);
        if (limit != null) {
            a.put(RunValidatedSqlArgs.LIMIT, limit);
        }
        return callTool(WarehouseMcpTools.RUN_VALIDATED_SQL, a);
    }

    /**
     * Calls any tool by name ({@link WarehouseMcpTools}).
     *
     * @param tool the tool's name
     * @param arguments its arguments
     * @return the structured result
     */
    public WarehouseMcpResult callTool(String tool, Map<String, Object> arguments) {
        McpSchema.CallToolResult result;
        try {
            result = client.callTool(McpSchema.CallToolRequest.builder(tool).arguments(arguments).build());
        } catch (RuntimeException e) {
            throw WarehouseMcpErrors.map(tool, e);
        }
        CorraServiceException refused = WarehouseMcpErrors.toolError(tool, result);
        if (refused != null) {
            throw refused;
        }
        return new WarehouseMcpResult(result.structuredContent() != null ? Json.mapper().valueToTree(result.structuredContent())
                : parseText(result));
    }

    /**
     * Reads a resource ({@link WarehouseMcpTools#RESOURCE_METRICS}, {@link WarehouseMcpTools#RESOURCE_DATASETS} or
     * {@code warehouse://metrics/<metric_id>}). A read is a call (receipt and audit) but never counts against the budget.
     *
     * @param uri the resource
     * @return its JSON content
     */
    public JsonNode readResource(String uri) {
        McpSchema.ReadResourceResult r;
        try {
            r = client.readResource(McpSchema.ReadResourceRequest.builder(uri).build());
        } catch (RuntimeException e) {
            throw WarehouseMcpErrors.map(uri, e);
        }
        for (McpSchema.ResourceContents c : r.contents()) {
            if (c instanceof McpSchema.TextResourceContents) {
                try {
                    return Json.mapper().readTree(((McpSchema.TextResourceContents) c).text());
                } catch (IOException e) {
                    throw new co.timefiber.corra.core.exception.CorraClientException("The resource " + uri + " is not JSON.", e);
                }
            }
        }
        throw new co.timefiber.corra.core.exception.CorraClientException("The resource " + uri + " has no text content.");
    }

    private static JsonNode parseText(McpSchema.CallToolResult result) {
        String text = WarehouseMcpErrors.text(result);
        int brace = text.indexOf('{');
        try {
            return brace < 0 ? Json.mapper().createObjectNode() : Json.mapper().readTree(text.substring(brace));
        } catch (IOException e) {
            return Json.mapper().createObjectNode();
        }
    }

    @Override
    public void close() {
        client.closeGracefully();
    }

    /** Builds a {@link CorraWarehouseMcp}. */
    public static final class Builder {
        private final WarehouseMcpConfiguration.Builder config = WarehouseMcpConfiguration.builder();
        private WarehouseMcpConfiguration configuration;
        private WarehouseMcpTokenProvider tokenProvider;
        private Duration requestTimeout;
        private String clientName = "corra-sdk-java";
        private Consumer<McpClient.SyncSpec> customizer;
        private Sleeper sleeper = d -> {
            try {
                Thread.sleep(d.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new co.timefiber.corra.core.exception.CorraClientException("Interrupted while waiting for a query job", e);
            }
        };

        private Builder() {
        }

        /**
         * @param v a complete configuration (replaces the individual settings below)
         * @return this
         */
        public Builder configuration(WarehouseMcpConfiguration v) { this.configuration = v; return this; }

        /**
         * @param v the workload's Audience, {@code https://<host>/mcp}
         * @return this
         */
        public Builder endpoint(URI v) { config.endpoint(v); return this; }

        /**
         * @param v the workload's Client ID
         * @return this
         */
        public Builder clientId(String v) { config.clientId(v); return this; }

        /**
         * @param v the PKCS#8 PEM private key file
         * @return this
         */
        public Builder privateKeyFile(Path v) { config.privateKeyFile(v); return this; }

        /**
         * @param v the scope to ask for
         * @return this
         */
        public Builder scope(String v) { config.scope(v); return this; }

        /**
         * @param v a token provider to share (its configuration is used)
         * @return this
         */
        public Builder tokenProvider(WarehouseMcpTokenProvider v) { this.tokenProvider = v; return this; }

        /**
         * @param v how long one MCP request may take (default: the read timeout)
         * @return this
         */
        public Builder requestTimeout(Duration v) { this.requestTimeout = v; return this; }

        /**
         * @param v the client name sent in {@code initialize}
         * @return this
         */
        public Builder clientName(String v) { this.clientName = v; return this; }

        /**
         * @param v changes to the MCP SDK client spec before it is built (capabilities, consumers)
         * @return this
         */
        public Builder mcpClient(Consumer<McpClient.SyncSpec> v) { this.customizer = v; return this; }

        Builder sleeper(Sleeper v) { this.sleeper = v; return this; }

        /** @return a connected client (discovery and the first token happen on the first request) */
        public CorraWarehouseMcp build() {
            return new CorraWarehouseMcp(this);
        }
    }
}
