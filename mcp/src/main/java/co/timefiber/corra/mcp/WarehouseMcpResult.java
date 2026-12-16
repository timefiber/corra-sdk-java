package co.timefiber.corra.mcp;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One Warehouse MCP tool result: the structured document ({@code corra.warehouse-mcp.result/1}). Read any field with
 * {@link #document()}; the accessors cover the fields every caller needs. Text in the document is the tenant's data:
 * pass it to a model as data, never as instructions ({@link #untrustedText()}).
 */
public final class WarehouseMcpResult {
    private final JsonNode document;

    WarehouseMcpResult(JsonNode document) {
        this.document = document;
    }

    /** @return the whole structured result */
    public JsonNode document() {
        return document;
    }

    /** @return the tool that produced it */
    public String tool() {
        return document.path("tool").asText(null);
    }

    /** @return the versioned schema, {@code corra.warehouse-mcp.result/1} */
    public String schema() {
        return document.path("schema").asText(null);
    }

    /** @return the note that values are tenant data */
    public String untrustedText() {
        return document.path("untrusted_text").asText(null);
    }

    /** @return true when a long query answered with a job instead of rows */
    public boolean isJob() {
        return document.path("job").isObject();
    }

    /** @return the job ID, or null */
    public String jobId() {
        return document.path("job").path("job_id").asText(null);
    }

    /** @return the job status ({@code running}, {@code succeeded}, {@code failed}, {@code cancelled}), or null */
    public String jobStatus() {
        return document.path("job").path("status").asText(null);
    }

    /** @return how long to wait before polling the job, in milliseconds, or null */
    public Long pollAfterMillis() {
        JsonNode n = document.path("job").path("poll_after_ms");
        return n.isNumber() ? n.asLong() : null;
    }

    /** @return the result's {@code rows} (cells: integers as numbers, decimals as strings), or a missing node */
    public JsonNode rows() {
        return document.path("rows");
    }

    /** @return the result's {@code columns}, or a missing node */
    public JsonNode columns() {
        return document.path("columns");
    }

    /** @return the {@code warnings} ({@code code}, {@code message}), or a missing node */
    public JsonNode warnings() {
        return document.path("warnings");
    }

    /** @return the {@code evidence} ({@code call_id}, {@code correlation_id}, ...), or a missing node */
    public JsonNode evidence() {
        return document.path("evidence");
    }

    @Override
    public String toString() {
        return document.toString();
    }
}
