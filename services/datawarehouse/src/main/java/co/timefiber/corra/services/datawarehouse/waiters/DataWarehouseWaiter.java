package co.timefiber.corra.services.datawarehouse.waiters;

import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.core.waiters.Waiter;
import co.timefiber.corra.core.waiters.WaiterAcceptor;
import co.timefiber.corra.core.waiters.WaiterOverrideConfiguration;
import co.timefiber.corra.core.waiters.WaiterResponse;
import co.timefiber.corra.services.datawarehouse.DataWarehouseClient;
import co.timefiber.corra.services.datawarehouse.model.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Waiters for Corra Data Warehouse: each polls an operation until the resource reaches the state waited for
 * (returns), a state it cannot leave for that one (throws {@link WaiterFailureException}), or the
 * limits run out (throws {@link WaiterFailureException}). The same waiters, with the same states, are in the
 * Corra SDKs for Python and .NET. Override the limits per call:
 *
 * <pre>{@code
 * client.waiter().waitUntilUploadLoaded(r -> r..., c -> c.maxWait(Duration.ofMinutes(30)));
 * }</pre>
 */
public final class DataWarehouseWaiter {
    /** {@code load.status} values that end {@code waitUntilUploadLoaded} with success. */
    public static final List<String> UPLOAD_LOADED_SUCCESS = list("loaded");
    /** {@code load.status} values that end {@code waitUntilUploadLoaded} with a failure. */
    public static final List<String> UPLOAD_LOADED_FAILURE_LOAD = list("held", "failed");
    /** Upload {@code status} values that end {@code waitUntilUploadLoaded} and {@code waitUntilUploadCompleted} with a failure. */
    public static final List<String> UPLOAD_FAILURE = list("aborted", "expired");
    /** Upload {@code status} values that end {@code waitUntilUploadCompleted} with success. */
    public static final List<String> UPLOAD_COMPLETED_SUCCESS = list("uploaded");
    /** Pipeline run {@code status} values that end {@code waitUntilPipelineRunComplete} with success. */
    public static final List<String> PIPELINE_RUN_SUCCESS = list("succeeded");
    /** Pipeline run {@code status} values that end {@code waitUntilPipelineRunComplete} with a failure. */
    public static final List<String> PIPELINE_RUN_FAILURE = list("failed", "upstream_failed", "skipped", "cancelled");

    private final DataWarehouseClient client;

    private DataWarehouseWaiter(DataWarehouseClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    /**
     * @param client the client to poll with
     * @return the waiters
     */
    public static DataWarehouseWaiter create(DataWarehouseClient client) {
        return new DataWarehouseWaiter(client);
    }

    private static boolean in(String value, List<String> states) {
        return value != null && states.contains(value);
    }

    private static List<String> list(String... v) {
        return Collections.unmodifiableList(Arrays.asList(v));
    }

    private static WaiterOverrideConfiguration override(Consumer<WaiterOverrideConfiguration.Builder> c) {
        WaiterOverrideConfiguration.Builder b = WaiterOverrideConfiguration.builder();
        if (c != null) {
            c.accept(b);
        }
        return b.build();
    }

    /**
     * Waits until the pipeline has loaded an uploaded file ({@code load.status} {@code loaded}). Stops with a {@link WaiterFailureException} when the load is {@code held} (its columns changed: a person decides in the Data Warehouse console) or {@code failed}, or the upload was {@code aborted} or {@code expired} (the file never reached the folder). Defaults: a poll every 10 seconds for at most 30 minutes.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadLoaded(GetUploadRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetUploadResponse> w = Waiter.<GetUploadResponse>builder("waitUntilUploadLoaded")
                .delay(Duration.ofSeconds(10)).maxWait(Duration.ofMinutes(30)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> r.load() != null && in(r.load().statusAsString(), UPLOAD_LOADED_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.statusAsString(), UPLOAD_FAILURE) || (r.load() != null && in(r.load().statusAsString(), UPLOAD_LOADED_FAILURE_LOAD)),
                        r -> "the upload is " + r.statusAsString() + (r.load() == null ? "" : ", its load " + r.load().statusAsString())))
                .build();
        return w.run(() -> client.getUpload(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadLoaded(GetUploadRequest request) {
        return waitUntilUploadLoaded(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadLoaded(Consumer<GetUploadRequest.Builder> request) {
        return waitUntilUploadLoaded(GetUploadRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadLoaded(Consumer<GetUploadRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilUploadLoaded(GetUploadRequest.builder().applyMutation(request).build(), override(override));
    }

    /**
     * Waits until an upload is complete: the file is in the folder ({@code status} {@code uploaded}). Stops with a {@link WaiterFailureException} when it was {@code aborted} or {@code expired}. Defaults: a poll every 5 seconds for at most 30 minutes.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadCompleted(GetUploadRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetUploadResponse> w = Waiter.<GetUploadResponse>builder("waitUntilUploadCompleted")
                .delay(Duration.ofSeconds(5)).maxWait(Duration.ofMinutes(30)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(r.statusAsString(), UPLOAD_COMPLETED_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.statusAsString(), UPLOAD_FAILURE),
                        r -> "the upload is " + r.statusAsString()))
                .build();
        return w.run(() -> client.getUpload(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadCompleted(GetUploadRequest request) {
        return waitUntilUploadCompleted(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadCompleted(Consumer<GetUploadRequest.Builder> request) {
        return waitUntilUploadCompleted(GetUploadRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetUploadResponse> waitUntilUploadCompleted(Consumer<GetUploadRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilUploadCompleted(GetUploadRequest.builder().applyMutation(request).build(), override(override));
    }

    /**
     * Waits until a pipeline run (for example the one {@code StartPipelineRun} started: its operation's {@code result} names it) has succeeded ({@code status} {@code succeeded}). Stops with a {@link WaiterFailureException} when it {@code failed}, {@code upstream_failed}, was {@code skipped} or {@code cancelled}. Defaults: a poll every 15 seconds for at most 2 hours.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetPipelineRunResponse> waitUntilPipelineRunComplete(GetPipelineRunRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetPipelineRunResponse> w = Waiter.<GetPipelineRunResponse>builder("waitUntilPipelineRunComplete")
                .delay(Duration.ofSeconds(15)).maxWait(Duration.ofHours(2)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(r.status(), PIPELINE_RUN_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.status(), PIPELINE_RUN_FAILURE),
                        r -> "pipeline run " + r.runId() + " is " + r.status()))
                .build();
        return w.run(() -> client.getPipelineRun(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetPipelineRunResponse> waitUntilPipelineRunComplete(GetPipelineRunRequest request) {
        return waitUntilPipelineRunComplete(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetPipelineRunResponse> waitUntilPipelineRunComplete(Consumer<GetPipelineRunRequest.Builder> request) {
        return waitUntilPipelineRunComplete(GetPipelineRunRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetPipelineRunResponse> waitUntilPipelineRunComplete(Consumer<GetPipelineRunRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilPipelineRunComplete(GetPipelineRunRequest.builder().applyMutation(request).build(), override(override));
    }
}
