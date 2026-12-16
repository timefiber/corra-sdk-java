package co.timefiber.corra.services.intelligence.waiters;

import co.timefiber.corra.core.exception.WaiterFailureException;
import co.timefiber.corra.core.waiters.Waiter;
import co.timefiber.corra.core.waiters.WaiterAcceptor;
import co.timefiber.corra.core.waiters.WaiterOverrideConfiguration;
import co.timefiber.corra.core.waiters.WaiterResponse;
import co.timefiber.corra.services.intelligence.IntelligenceClient;
import co.timefiber.corra.services.intelligence.model.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Waiters for Corra Intelligence: each polls an operation until the resource reaches the state waited for
 * (returns), a state it cannot leave for that one (throws {@link WaiterFailureException}), or the
 * limits run out (throws {@link WaiterFailureException}). The same waiters, with the same states, are in the
 * Corra SDKs for Python and .NET. Override the limits per call:
 *
 * <pre>{@code
 * client.waiter().waitUntilAnalysisRunComplete(r -> r..., c -> c.maxWait(Duration.ofMinutes(30)));
 * }</pre>
 */
public final class IntelligenceWaiter {
    /** Analysis run {@code status} values that end {@code waitUntilAnalysisRunComplete} with success. */
    public static final List<String> ANALYSIS_RUN_SUCCESS = list("complete");
    /** Analysis run {@code status} values that end {@code waitUntilAnalysisRunComplete} with a failure. */
    public static final List<String> ANALYSIS_RUN_FAILURE = list("failed", "cancelled");
    /** Discovery run {@code status} values that end {@code waitUntilDiscoveryRunComplete} with success. */
    public static final List<String> DISCOVERY_RUN_SUCCESS = list("completed", "reviewing");
    /** Discovery run {@code status} values that end {@code waitUntilDiscoveryRunComplete} with a failure. */
    public static final List<String> DISCOVERY_RUN_FAILURE = list("failed", "cancelled", "awaiting_input");
    /** Scheduled analysis run {@code status} values that end {@code waitUntilScheduledAnalysisRunComplete} with success. */
    public static final List<String> SCHEDULED_ANALYSIS_RUN_SUCCESS = list("completed", "no_change");
    /** Scheduled analysis run {@code status} values that end {@code waitUntilScheduledAnalysisRunComplete} with a failure. */
    public static final List<String> SCHEDULED_ANALYSIS_RUN_FAILURE = list("failed", "blocked", "skipped", "cancelled");

    private final IntelligenceClient client;

    private IntelligenceWaiter(IntelligenceClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    /**
     * @param client the client to poll with
     * @return the waiters
     */
    public static IntelligenceWaiter create(IntelligenceClient client) {
        return new IntelligenceWaiter(client);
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
     * Waits until an analysis run is {@code complete} (then read its {@code findings}). Stops with a {@link WaiterFailureException} when it {@code failed} or was {@code cancelled}. Defaults: a poll every 5 seconds for at most 15 minutes.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnalysisRunResponse> waitUntilAnalysisRunComplete(GetAnalysisRunRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetAnalysisRunResponse> w = Waiter.<GetAnalysisRunResponse>builder("waitUntilAnalysisRunComplete")
                .delay(Duration.ofSeconds(5)).maxWait(Duration.ofMinutes(15)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(r.statusAsString(), ANALYSIS_RUN_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.statusAsString(), ANALYSIS_RUN_FAILURE),
                        r -> "the analysis run is " + r.statusAsString() + (r.errorCode() == null ? "" : " (" + r.errorCodeAsString() + ")")))
                .build();
        return w.run(() -> client.getAnalysisRun(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnalysisRunResponse> waitUntilAnalysisRunComplete(GetAnalysisRunRequest request) {
        return waitUntilAnalysisRunComplete(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnalysisRunResponse> waitUntilAnalysisRunComplete(Consumer<GetAnalysisRunRequest.Builder> request) {
        return waitUntilAnalysisRunComplete(GetAnalysisRunRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnalysisRunResponse> waitUntilAnalysisRunComplete(Consumer<GetAnalysisRunRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilAnalysisRunComplete(GetAnalysisRunRequest.builder().applyMutation(request).build(), override(override));
    }

    /**
     * Waits until a discovery (rediscovery) run of a data source has finished its work: {@code completed}, or {@code reviewing} (a model awaits a person's review in Corra). Stops with a {@link WaiterFailureException} when it {@code failed}, was {@code cancelled} or needs answers from a person ({@code awaiting_input}). Defaults: a poll every 15 seconds for at most 1 hour.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetDiscoveryRunResponse> waitUntilDiscoveryRunComplete(GetDiscoveryRunRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetDiscoveryRunResponse> w = Waiter.<GetDiscoveryRunResponse>builder("waitUntilDiscoveryRunComplete")
                .delay(Duration.ofSeconds(15)).maxWait(Duration.ofHours(1)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(r.statusAsString(), DISCOVERY_RUN_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.statusAsString(), DISCOVERY_RUN_FAILURE),
                        r -> "the discovery run is " + r.statusAsString() + (r.errorCode() == null ? "" : " (" + r.errorCode() + ")")))
                .build();
        return w.run(() -> client.getDiscoveryRun(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetDiscoveryRunResponse> waitUntilDiscoveryRunComplete(GetDiscoveryRunRequest request) {
        return waitUntilDiscoveryRunComplete(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetDiscoveryRunResponse> waitUntilDiscoveryRunComplete(Consumer<GetDiscoveryRunRequest.Builder> request) {
        return waitUntilDiscoveryRunComplete(GetDiscoveryRunRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetDiscoveryRunResponse> waitUntilDiscoveryRunComplete(Consumer<GetDiscoveryRunRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilDiscoveryRunComplete(GetDiscoveryRunRequest.builder().applyMutation(request).build(), override(override));
    }

    /**
     * Waits until the narrative and follow-up questions of an Insights Agent answer are settled: {@code ready} true, or {@code unavailable} true (none could be written: {@code insights} is null; Corra says to stop polling). Check {@code unavailable()} of the response. Defaults: a poll every 2 seconds for at most 3 minutes.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnswerInsightsResponse> waitUntilAnswerInsightsReady(GetAnswerInsightsRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetAnswerInsightsResponse> w = Waiter.<GetAnswerInsightsResponse>builder("waitUntilAnswerInsightsReady")
                .delay(Duration.ofSeconds(2)).maxWait(Duration.ofMinutes(3)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> Boolean.TRUE.equals(r.ready()) || Boolean.TRUE.equals(r.unavailable())))
                .build();
        return w.run(() -> client.getAnswerInsights(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnswerInsightsResponse> waitUntilAnswerInsightsReady(GetAnswerInsightsRequest request) {
        return waitUntilAnswerInsightsReady(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnswerInsightsResponse> waitUntilAnswerInsightsReady(Consumer<GetAnswerInsightsRequest.Builder> request) {
        return waitUntilAnswerInsightsReady(GetAnswerInsightsRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetAnswerInsightsResponse> waitUntilAnswerInsightsReady(Consumer<GetAnswerInsightsRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilAnswerInsightsReady(GetAnswerInsightsRequest.builder().applyMutation(request).build(), override(override));
    }

    /**
     * Waits until a run of a scheduled analysis (for example the one {@code RunScheduledAnalysis} started) has finished: {@code completed} or {@code no_change}. Stops with a {@link WaiterFailureException} when it {@code failed}, was {@code blocked}, {@code skipped} or {@code cancelled}. Defaults: a poll every 10 seconds for at most 30 minutes.
     *
     * @param request the request polled
     * @param override changes to the limits, or null
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetScheduledAnalysisRunResponse> waitUntilScheduledAnalysisRunComplete(GetScheduledAnalysisRunRequest request, WaiterOverrideConfiguration override) {
        Waiter<GetScheduledAnalysisRunResponse> w = Waiter.<GetScheduledAnalysisRunResponse>builder("waitUntilScheduledAnalysisRunComplete")
                .delay(Duration.ofSeconds(10)).maxWait(Duration.ofMinutes(30)).maxAttempts(Integer.MAX_VALUE)
                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(r.statusAsString(), SCHEDULED_ANALYSIS_RUN_SUCCESS)))
                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(r.statusAsString(), SCHEDULED_ANALYSIS_RUN_FAILURE),
                        r -> "the scheduled analysis run is " + r.statusAsString()))
                .build();
        return w.run(() -> client.getScheduledAnalysisRun(request), override);
    }

    /**
     * Polls with the default limits.
     *
     * @param request the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetScheduledAnalysisRunResponse> waitUntilScheduledAnalysisRunComplete(GetScheduledAnalysisRunRequest request) {
        return waitUntilScheduledAnalysisRunComplete(request, (WaiterOverrideConfiguration) null);
    }

    /**
     * Polls with the default limits.
     *
     * @param request sets up the request polled
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetScheduledAnalysisRunResponse> waitUntilScheduledAnalysisRunComplete(Consumer<GetScheduledAnalysisRunRequest.Builder> request) {
        return waitUntilScheduledAnalysisRunComplete(GetScheduledAnalysisRunRequest.builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);
    }

    /**
     * @param request sets up the request polled
     * @param override changes to the limits (maxWait, maxAttempts, delay)
     * @return the last response
     * @throws WaiterFailureException if the resource cannot reach the state, or the limits ran out
     */
    public WaiterResponse<GetScheduledAnalysisRunResponse> waitUntilScheduledAnalysisRunComplete(Consumer<GetScheduledAnalysisRunRequest.Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {
        return waitUntilScheduledAnalysisRunComplete(GetScheduledAnalysisRunRequest.builder().applyMutation(request).build(), override(override));
    }
}
