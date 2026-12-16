package co.timefiber.corra.examples;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.internal.BaseClientBuilder;
import co.timefiber.corra.core.internal.SystemSettings;
import co.timefiber.corra.services.intelligence.IntelligenceClient;
import co.timefiber.corra.services.intelligence.IntelligenceClientBuilder;
import co.timefiber.corra.services.intelligence.model.*;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Collections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The Corra Intelligence samples of the developer guide, run against a mock Corra Intelligence.
 * scripts/export-doc-snippets.py copies the regions between "snippet-start" and "snippet-end".
 */
class IntelligenceExamplesTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final String API = "/v1/analytics";
    static final String JSON = "application/json";
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream realOut;

    static void stubGet(String path, String body) {
        wm.stubFor(get(urlPathEqualTo(API + path)).willReturn(aResponse().withHeader("Content-Type", JSON).withBody(body)));
    }

    static void stubPost(String path, int status, String body) {
        wm.stubFor(post(urlPathEqualTo(API + path)).willReturn(aResponse().withStatus(status).withHeader("Content-Type", JSON).withBody(body)));
    }

    @SuppressWarnings("unchecked")
    static IntelligenceClient client() {
        IntelligenceClientBuilder b = IntelligenceClient.builder()
                .endpointOverride(URI.create(wm.baseUrl() + API))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")));
        BaseClientBuilder<IntelligenceClientBuilder, IntelligenceClient> base = (BaseClientBuilder<IntelligenceClientBuilder, IntelligenceClient>) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(d -> { });
        return b.build();
    }

    @BeforeEach
    void stubs() {
        realOut = System.out;
        System.setOut(new PrintStream(out, true));
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", JSON)
                .withBody("{\"access_token\":\"tok-ai\",\"expires_in\":900}")));
        stubPost("/ai/chat", 201, "{\"chat_id\":\"c1\",\"session_id\":\"s1\",\"message_id\":\"m-42\",\"title\":\"Loan disbursements by branch\","
                + "\"sql\":\"select branch, sum(amount) from loans group by 1\",\"chart_type\":\"bar\","
                + "\"charts\":[{\"title\":\"Disbursements by branch\",\"chart_type\":\"bar\"}]}");
        stubGet("/ai/chat/messages/m-42/insights", "{\"ready\":true,\"insights\":\"Ikeja led disbursements.\",\"unavailable\":false,"
                + "\"follow_ups\":[\"How did that compare with November?\"],\"credits_charged\":\"0.40\"}");
        stubGet("/dashboards", "{\"items\":[{\"dashboard_id\":\"8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90\",\"title\":\"Loan book\"}],\"next_token\":null}");
        stubGet("/charts/3f1c2a9e-7b4d-4e0a-9c55-0d2b6a1e8f42/data", "{\"columns\":[\"month\",\"disbursed\"],\"data\":[[\"2026-11-01\",1250000.5]],"
                + "\"row_count\":1}");
        stubPost("/analysis/dashboard/8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90", 200, "{\"status\":\"running\",\"run_id\":\"r-7\",\"filter_hash\":\"h\"}");
        stubGet("/analysis/run/r-7", "{\"run_id\":\"r-7\",\"status\":\"complete\",\"filter_hash\":\"h\",\"findings\":[{\"title\":\"Arrears up 4%\","
                + "\"summary\":\"Mostly in two branches\"}]}");
        stubGet("/data-sources/5b2e9c1a-0d3f-4a7e-8b6c-2f1d0e9a8c74/forecasts", "{\"data_source_id\":\"5b2e9c1a-0d3f-4a7e-8b6c-2f1d0e9a8c74\","
                + "\"sections\":[{\"metric_key\":\"loan_disbursements\",\"grain\":\"month\",\"quality_band\":\"high\"}]}");
        stubGet("/data-sources/5b2e9c1a-0d3f-4a7e-8b6c-2f1d0e9a8c74/forecasts/loan_disbursements", "{\"metric_key\":\"loan_disbursements\","
                + "\"forecast\":[{\"period_start\":\"2027-01-01\",\"forecast\":1300000.0,\"lower_80\":1200000.0,\"upper_80\":1400000.0}]}");
        stubPost("/ai/schedules", 201, "{\"schedule_id\":\"c41d7e2a-9b3f-4a60-8e15-7d2c0b9a6f31\",\"name\":\"Weekly loan book review\","
                + "\"status\":\"active\",\"next_run_at\":\"2026-12-21T06:00:00Z\"}");
        stubPost("/ai/schedules/c41d7e2a-9b3f-4a60-8e15-7d2c0b9a6f31/run", 200, "{\"run\":{\"run_id\":\"sr-1\",\"status\":\"queued\"}}");
        stubGet("/ai/schedules/c41d7e2a-9b3f-4a60-8e15-7d2c0b9a6f31/runs/sr-1", "{\"run_id\":\"sr-1\",\"run_label\":\"Run 1\",\"status\":\"completed\","
                + "\"outcome\":\"3 findings\"}");
        stubGet("/ai/schedules", "{\"items\":[{\"schedule_id\":\"c41d7e2a-9b3f-4a60-8e15-7d2c0b9a6f31\",\"name\":\"Weekly loan book review\","
                + "\"display_status\":\"active\",\"next_run_at\":\"2026-12-21T06:00:00Z\"}],\"next_token\":null}");
        stubGet("/caller-identity", "{\"organisation_id\":\"7d3c1a2e-5b6f-4c8d-9e0a-1b2c3d4e5f60\",\"principal_type\":\"access_key\","
                + "\"access_key_id\":\"CAKQ2D7N4V6X2Z3B5C7H\",\"roles\":[\"analyst\"],\"permissions\":[\"dashboard.view\"]}");
    }

    @AfterEach
    void restore() {
        System.setOut(realOut);
        for (String p : new String[] {"corra.accessKeyId", "corra.secretAccessKey", "corra.endpointUrl.intelligence", "corra.endpointUrl.account"}) {
            System.clearProperty(p);
        }
    }

    @Test
    void askProgramUsesTheDefaultChain() {
        System.setProperty("corra.accessKeyId", "CAKQ2D7N4V6X2Z3B5C7H");
        System.setProperty("corra.secretAccessKey", "s3cret-0123456789");
        System.setProperty("corra.endpointUrl.intelligence", wm.baseUrl() + API);
        System.setProperty("corra.endpointUrl.account", wm.baseUrl() + "/oauth2/token");
        AskExample.main(new String[0]);
        String printed = out.toString();
        assertTrue(printed.contains("Loan disbursements by branch"), printed);
        assertTrue(printed.contains("Ikeja led disbursements."), printed);
        assertTrue(printed.contains("- How did that compare with November?"), printed);
        wm.verify(postRequestedFor(urlEqualTo(API + "/ai/chat")).withHeader("Idempotency-Key", matching("[0-9a-f-]{36}")));
    }

    @Test
    void dashboardsAnalysisForecastsReportsIdentity() {
        try (IntelligenceClient ai = client()) {
            // snippet-start:intelligence-dashboards
            ai.listDashboardsPaginator().items()
                .forEach(d -> System.out.println(d.dashboardId() + " " + d.title()));

            GetChartDataResponse data = ai.getChartData(r -> r
                .chartId("3f1c2a9e-7b4d-4e0a-9c55-0d2b6a1e8f42")
                .grain(GetChartDataRequestGrain.MONTH));
            System.out.println(data.columns());
            data.data().forEach(row -> System.out.println(row));
            // snippet-end:intelligence-dashboards

            // snippet-start:intelligence-analysis
            StartDashboardAnalysisResponse started = ai.startDashboardAnalysis(r -> r
                .dashboardId("8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90"));

            GetAnalysisRunResponse done = ai.waiter()
                .waitUntilAnalysisRunComplete(r -> r.runId(started.runId()),
                                              c -> c.maxWait(Duration.ofMinutes(15)))
                .matched().response().orElseThrow();

            done.findings().forEach(f -> System.out.println("- " + f.title() + ": " + f.summary()));
            // snippet-end:intelligence-analysis

            // snippet-start:intelligence-forecasts
            String source = "5b2e9c1a-0d3f-4a7e-8b6c-2f1d0e9a8c74";
            ai.listForecasts(r -> r.dataSourceId(source)).sections()
                .forEach(s -> System.out.println(s.metricKey() + " " + s.grain() + " " + s.qualityBand()));

            GetForecastResponse forecast = ai.getForecast(r -> r
                .dataSourceId(source).metricKey("loan_disbursements"));
            forecast.forecast().forEach(p -> System.out.println(
                p.periodStart() + " " + p.forecast() + " [" + p.lower80() + ", " + p.upper80() + "]"));
            // snippet-end:intelligence-forecasts

            // snippet-start:intelligence-reports
            // A weekly analysis of a dashboard, owned by the access key. Fields as in the Scheduled analyses page.
            JsonNodeFactory json = JsonNodeFactory.instance;
            ObjectNode recurrence = json.objectNode().put("frequency", "weekly").put("weekday", 1).put("time", "07:00");
            CreateScheduledAnalysisResponse schedule = ai.createScheduledAnalysis(r -> r
                .name("Weekly loan book review")
                .source(ScheduleSource.builder().type(ScheduleSourceType.DASHBOARD).id("8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90").build())
                .objectives("material_changes", "anomalies")
                .schedule(ScheduleTiming.builder().recurrence(recurrence).timezone("Africa/Lagos").build()));
            System.out.println(schedule.scheduleId() + " next run " + schedule.nextRunAt());

            // Run it now, and wait for the run to finish.
            RunScheduledAnalysisResponse run = ai.runScheduledAnalysis(r -> r.scheduleId(schedule.scheduleId()));
            GetScheduledAnalysisRunResponse finished = ai.waiter()
                .waitUntilScheduledAnalysisRunComplete(r -> r.scheduleId(schedule.scheduleId()).runId(run.run().runId()))
                .matched().response().orElseThrow();
            System.out.println(finished.runLabel() + " " + finished.status() + ": " + finished.outcome());

            ai.listScheduledAnalysesPaginator().items()
                .forEach(s -> System.out.println(s.scheduleId() + " " + s.name() + " " + s.displayStatus() + " next " + s.nextRunAt()));
            // snippet-end:intelligence-reports

            GetCallerIdentityResponse me = ai.getCallerIdentity();
            System.out.println(me.principalType() + " " + me.accessKeyId() + " " + me.roles());
        }
        String printed = out.toString();
        assertTrue(printed.contains("8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90 Loan book"), printed);
        assertTrue(printed.contains("[month, disbursed]"), printed);
        assertTrue(printed.contains("- Arrears up 4%: Mostly in two branches"), printed);
        assertTrue(printed.contains("loan_disbursements month high"), printed);
        assertTrue(printed.contains("2027-01-01 1300000.0 [1200000.0, 1400000.0]"), printed);
        assertTrue(printed.contains("c41d7e2a-9b3f-4a60-8e15-7d2c0b9a6f31 next run 2026-12-21T06:00:00Z"), printed);
        assertTrue(printed.contains("Run 1 completed: 3 findings"), printed);
        assertTrue(printed.contains("Weekly loan book review active"), printed);
        assertTrue(printed.contains("access_key CAKQ2D7N4V6X2Z3B5C7H [analyst]"), printed);
        wm.verify(postRequestedFor(urlEqualTo(API + "/ai/schedules")).withHeader("Idempotency-Key", matching("[0-9a-f-]{36}"))
                .withRequestBody(equalToJson("{\"name\":\"Weekly loan book review\",\"source\":{\"type\":\"dashboard\","
                        + "\"id\":\"8a7d0c3e-2f41-4b6a-9d10-5c3e7f2a1b90\"},\"objectives\":[\"material_changes\",\"anomalies\"],"
                        + "\"schedule\":{\"recurrence\":{\"frequency\":\"weekly\",\"weekday\":1,\"time\":\"07:00\"},\"timezone\":\"Africa/Lagos\"}}",
                        true, false)));
    }
}
