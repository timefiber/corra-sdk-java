package co.timefiber.corra.examples;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.Cell;
import co.timefiber.corra.core.auth.CorraCredentialsProvider;
import co.timefiber.corra.core.auth.ProfileCredentialsProvider;
import co.timefiber.corra.core.exception.AccessDeniedException;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.ThrottlingException;
import co.timefiber.corra.core.exception.CorraServiceException;
import co.timefiber.corra.core.retry.RetryPolicy;
import co.timefiber.corra.services.datawarehouse.DataWarehouseClient;
import co.timefiber.corra.services.datawarehouse.TestSupport;
import co.timefiber.corra.services.datawarehouse.model.*;
import co.timefiber.corra.services.datawarehouse.transfer.UploadFileRequest;
import co.timefiber.corra.services.dbaas.DbaasClient;
import co.timefiber.corra.services.intelligence.IntelligenceClient;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The Java code samples of the developer guide (docs.corra.timefiber.co/sdk-for-java), run against a
 * mock Corra Data Warehouse. scripts/export-doc-snippets.py copies the regions between
 * "snippet-start" and "snippet-end" into tf-corra-docs content/snippets/java/.
 */
class DataWarehouseExamplesTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final String BASE = "/api/public/dw/v1";
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream realOut;

    static String upload(String status, String load, String rows) {
        return "{\"upload_id\":\"upl_01JF3Q8Y5N2W0R7T6V4X9Z1B3C\",\"folder\":\"loans-daily\",\"file_name\":\"loans-2026-12-16.csv\","
                + "\"status\":\"" + status + "\",\"size_bytes\":31,\"part_size_bytes\":8388608,\"parts_total\":1,\"parts_received\":1,"
                + "\"created_at\":\"2026-12-16T10:00:00Z\",\"expires_at\":\"2026-12-17T10:00:00Z\",\"completed_at\":\"2026-12-16T10:00:05Z\","
                + "\"load\":{\"status\":\"" + load + "\",\"rows_loaded\":" + rows + "}}";
    }

    @BeforeEach
    void stubs() throws Exception {
        realOut = System.out;
        System.setOut(new PrintStream(out, true));
        TestSupport.stubToken(wm, "tok-example");
        wm.stubFor(post(urlEqualTo(BASE + "/uploads")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(upload("uploading", "none", "null"))));
        wm.stubFor(put(urlPathMatching(BASE + "/uploads/upl_[A-Z0-9]+/parts/1")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"upload_id\":\"upl_01JF3Q8Y5N2W0R7T6V4X9Z1B3C\","
                        + "\"part_number\":1,\"size_bytes\":31,\"sha256\":\"x\",\"parts_received\":1}")));
        wm.stubFor(post(urlPathMatching(BASE + "/uploads/upl_[A-Z0-9]+/complete")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(upload("uploaded", "waiting", "null"))));
        wm.stubFor(get(urlPathMatching(BASE + "/uploads/upl_[A-Z0-9]+")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(upload("uploaded", "loaded", "1200"))));
        wm.stubFor(get(urlPathEqualTo(BASE + "/uploads")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[" + upload("uploaded", "loaded", "1200") + "],\"next_token\":null}")));
        wm.stubFor(get(urlPathEqualTo(BASE + "/drop-folders")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[{\"name\":\"loans-daily\",\"source_id\":\"src_7HQ2M4\",\"source_name\":\"Loan book\"}],\"next_token\":null}")));
        wm.stubFor(get(urlEqualTo(BASE + "/caller-identity")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withHeader("RateLimit-Policy", "\"access-key\";q=1200;w=60").withHeader("RateLimit", "\"access-key\";r=1187;t=42")
                .withBody("{\"principal_type\":\"access_key\",\"access_key_id\":\"CAKQ2D7N4V6X2Z3B5C7H\",\"organisation_id\":\"org\","
                        + "\"environment\":\"production\",\"workspace_id\":\"ws\",\"roles\":[\"data_engineer\"],\"folders\":[\"loans-daily\"],"
                        + "\"permissions\":[\"console.files.upload\",\"console.marts.read\"],\"expires_at\":\"2027-03-01T00:00:00Z\","
                        + "\"token_expires_at\":\"2026-12-16T10:15:00Z\"}")));
        wm.stubFor(get(urlPathEqualTo(BASE + "/sources")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[{\"source_id\":\"src_7HQ2M4\",\"name\":\"Loan book\",\"kind\":\"file_drop\",\"mode\":\"append\","
                        + "\"status\":\"healthy\",\"freshness\":\"fresh\",\"folder\":\"loans-daily\"}],\"next_token\":null}")));
        wm.stubFor(get(urlPathEqualTo(BASE + "/sources/src_7HQ2M4")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"source_id\":\"src_7HQ2M4\",\"name\":\"Loan book\",\"kind\":\"file_drop\",\"mode\":\"append\","
                        + "\"status\":\"healthy\",\"freshness\":\"fresh\",\"watermark_at\":\"2026-12-16T09:00:00Z\",\"quarantined_rows\":0}")));
        wm.stubFor(get(urlPathEqualTo(BASE + "/marts")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[{\"mart_id\":\"mart_2K9\",\"key\":\"loan_performance\",\"name\":\"Loan performance\","
                        + "\"status\":\"published\",\"lifecycle\":\"active\",\"publish_schema\":\"mart_loan_performance\",\"latest_version\":3}],"
                        + "\"next_token\":null}")));
        wm.stubFor(get(urlPathEqualTo(BASE + "/pipelines")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"items\":[{\"pipeline_id\":\"pl_loans\",\"name\":\"loans_daily\",\"title\":\"Loans daily\","
                        + "\"lifecycle\":\"active\",\"schedule\":\"0 6 * * *\",\"schedule_state\":\"active\"}],\"next_token\":null}")));
        wm.stubFor(post(urlEqualTo(BASE + "/pipelines/pl_loans/runs")).willReturn(aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"operation_id\":\"pop_9F2\",\"kind\":\"trigger\",\"state\":\"accepted\",\"pipeline_id\":\"pl_loans\","
                        + "\"created_at\":\"2026-12-16T10:00:00Z\"}")));
        wm.stubFor(get(urlEqualTo(BASE + "/pipeline-operations/pop_9F2")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"operation_id\":\"pop_9F2\",\"kind\":\"trigger\",\"state\":\"succeeded\",\"pipeline_id\":\"pl_loans\","
                        + "\"result\":{\"run_id\":\"run_41\",\"runtime_run_id\":\"manual__pop_9f2\"},\"created_at\":\"2026-12-16T10:00:00Z\"}")));
        wm.stubFor(get(urlEqualTo(BASE + "/pipelines/pl_loans/runs/run_41")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"run_id\":\"run_41\",\"runtime_run_id\":\"manual__pop_9f2\",\"display_id\":\"RUN-00041\",\"pipeline_id\":\"pl_loans\","
                        + "\"state\":\"success\",\"status\":\"succeeded\",\"sync_status\":\"synced\",\"trigger_source\":\"manual\",\"tasks\":[]}")));
        Files.createDirectories(Paths.get("exports"));
        Files.write(Paths.get("exports/loans-2026-12-16.csv"), "account_id,amount\nA-1,100\nA-2,250\n".getBytes());
    }

    @AfterEach
    void restore() {
        System.setOut(realOut);
        for (String p : new String[] {"corra.accessKeyId", "corra.secretAccessKey", "corra.endpointUrl.datawarehouse",
                "corra.endpointUrl.account"}) {
            System.clearProperty(p);
        }
    }

    @Test
    void uploadProgramUsesTheDefaultChain() {
        System.setProperty("corra.accessKeyId", TestSupport.KEY_ID);
        System.setProperty("corra.secretAccessKey", TestSupport.SECRET);
        System.setProperty("corra.endpointUrl.datawarehouse", wm.baseUrl() + "/api/public");
        System.setProperty("corra.endpointUrl.account", wm.baseUrl() + "/oauth2/token");
        UploadExample.main(new String[0]);
        assertTrue(out.toString().contains("Uploaded loans-2026-12-16.csv (31 bytes): upl_01JF3Q8Y5N2W0R7T6V4X9Z1B3C"), out.toString());
    }

    @Test
    void waitGetAndList() throws Exception {
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            CompleteUploadResponse upload = dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(),
                    Paths.get("exports/loans-2026-12-16.csv"));
            // snippet-start:dw-wait
            // Wait until Corra Data Warehouse has loaded the file. A held load (its columns changed: a person
            // decides in the Data Warehouse console) or a failed one ends the wait with a WaiterFailureException.
            GetUploadResponse loaded = dw.waiter()
                .waitUntilUploadLoaded(r -> r.uploadId(upload.uploadId()),
                                       c -> c.maxWait(Duration.ofMinutes(30)))
                .matched().response().orElseThrow();

            System.out.printf("%s: %s, %d rows loaded%n",
                loaded.fileName(), loaded.load().status(), loaded.load().rowsLoaded());
            // snippet-end:dw-wait

            // snippet-start:dw-get-upload
            GetUploadResponse u = dw.getUpload(r -> r.uploadId("upl_01JF3Q8Y5N2W0R7T6V4X9Z1B3C"));
            System.out.println(u.status());        // uploading, uploaded, aborted or expired (UploadStatus)
            System.out.println(u.load().status()); // none, waiting, loading, loaded, held, failed or paused (LoadStatus)
            System.out.println(u.responseMetadata().requestId()); // quote it to Timefiber support
            // snippet-end:dw-get-upload

            // snippet-start:dw-list-folders
            dw.listDropFoldersPaginator().items()
                .forEach(f -> System.out.println(f.name() + " -> " + f.sourceName()));
            // snippet-end:dw-list-folders

            // snippet-start:dw-list-uploads
            dw.listUploadsPaginator(r -> r.folder("loans-daily").status(UploadStatus.UPLOADED))
                .items()
                .forEach(x -> System.out.println(x.fileName() + " " + x.load().status() + " " + x.completedAt()));
            // snippet-end:dw-list-uploads

            // snippet-start:dw-sources
            dw.listSourcesPaginator().items()
                .forEach(src -> System.out.println(src.sourceId() + " " + src.name() + " " + src.kind() + " " + src.status()));

            GetSourceResponse source = dw.getSource(r -> r.sourceId("src_7HQ2M4"));
            System.out.printf("%s is %s, data up to %s, %d rows quarantined%n",
                source.name(), source.freshness(), source.watermarkAt(), source.quarantinedRows());
            // snippet-end:dw-sources

            // snippet-start:dw-pipelines
            dw.listPipelinesPaginator().items()
                .forEach(p -> System.out.println(p.pipelineId() + " " + p.title() + " " + p.schedule()));

            // Start a run (needs the Data Engineer role). Corra accepts it as an operation...
            StartPipelineRunResponse started = dw.startPipelineRun(r -> r
                .pipelineId("pl_loans")
                .note("Re-run after the late loan file"));
            GetPipelineOperationResponse op = dw.getPipelineOperation(r -> r.operationId(started.operationId()));
            while ("accepted".equals(op.state()) || "running".equals(op.state())) {
                Thread.sleep(5_000);
                String operationId = op.operationId();
                op = dw.getPipelineOperation(r -> r.operationId(operationId));
            }
            if (!"succeeded".equals(op.state())) {
                throw new IllegalStateException("The run was not started: " + op.error());
            }
            // ...whose result names the run: wait until it has finished.
            String runId = op.result().runId();
            GetPipelineRunResponse run = dw.waiter()
                .waitUntilPipelineRunComplete(r -> r.pipelineId("pl_loans").runId(runId),
                                              c -> c.maxWait(Duration.ofHours(2)))
                .matched().response().orElseThrow();
            System.out.println(run.displayId() + " " + run.status());
            // snippet-end:dw-pipelines

            // snippet-start:dw-marts
            dw.listMartsPaginator(r -> r.status("published")).items()
                .forEach(m -> System.out.println(m.key() + " v" + m.latestVersion() + " -> schema " + m.publishSchema()));
            // Each published mart is also its own Corra Intelligence data source: ask about it there.
            // snippet-end:dw-marts

            // snippet-start:caller-identity
            GetCallerIdentityResponse me = dw.getCallerIdentity();
            System.out.println(me.accessKeyId() + " in " + me.environment() + ", workspace " + me.workspaceId());
            System.out.println("roles " + me.roles() + ", folders " + me.folders() + ", key expires " + me.expiresAt());
            me.responseMetadata().rateLimit().ifPresent(rl ->
                System.out.println(rl.remaining().orElse(-1) + " calls left in this minute"));
            // snippet-end:caller-identity
        }
        String printed = out.toString();
        assertTrue(printed.contains("loans-2026-12-16.csv: loaded, 1200 rows loaded"), printed);
        assertTrue(printed.contains("loans-daily -> Loan book"), printed);
        assertTrue(printed.contains("src_7HQ2M4 Loan book file_drop healthy"), printed);
        assertTrue(printed.contains("Loan book is fresh, data up to 2026-12-16T09:00:00Z, 0 rows quarantined"), printed);
        assertTrue(printed.contains("pl_loans Loans daily 0 6 * * *"), printed);
        assertTrue(printed.contains("RUN-00041 succeeded"), printed);
        assertTrue(printed.contains("loan_performance v3 -> schema mart_loan_performance"), printed);
        assertTrue(printed.contains("CAKQ2D7N4V6X2Z3B5C7H in production, workspace ws"), printed);
        assertTrue(printed.contains("1187 calls left in this minute"), printed);
        wm.verify(postRequestedFor(urlEqualTo(BASE + "/pipelines/pl_loans/runs"))
                .withHeader("Idempotency-Key", com.github.tomakehurst.wiremock.client.WireMock.matching("[0-9a-f-]{36}")));
    }

    @Test
    void errors() {
        wm.stubFor(post(urlEqualTo(BASE + "/uploads")).atPriority(1).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/json").withHeader("X-Request-Id", "req-1")
                .withBody("{\"error\":{\"code\":\"FOLDER_NOT_PERMITTED\",\"message\":\"Not one of this key's folders\","
                        + "\"details\":{\"folder\":\"loans-daily\"}}}")));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            assertThrows(FolderNotPermittedException.class, () -> {
                // snippet-start:errors
                try {
                    dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(),
                                  Paths.get("exports/loans-2026-12-16.csv"));
                } catch (FolderNotPermittedException e) {
                    System.err.println("This access key may not upload to that folder.");
                    throw e;
                } catch (AccessDeniedException e) {
                    // Every 403 code (a category shared by all Corra products and SDKs).
                    System.err.println("Not allowed: " + e.errorCode());
                    throw e;
                } catch (ThrottlingException e) {
                    // The SDK already retried, honouring Retry-After: slow down.
                    throw e;
                } catch (CorraServiceException e) {
                    // Corra refused the request. Branch on the stable code; quote the request id to support.
                    System.err.printf("%s %s (request id %s)%n", e.errorCode(), e.errorMessage(), e.requestId());
                    if ("VALIDATION_FAILED".equals(e.errorCode())) {
                        System.err.println(e.details()); // e.g. {fields={file_name=already in the folder}}
                    }
                    throw e;
                } catch (CorraClientException e) {
                    // No usable response: no credentials, a network failure after every retry,
                    // or a local check such as a file that is not CSV.
                    throw e;
                }
                // snippet-end:errors
            });
        }
        wm.verify(1, postRequestedFor(urlEqualTo(BASE + "/uploads")));
    }

    @Test
    void clientsAndConfiguration() {
        // snippet-start:client-explicit
        CorraCredentialsProvider credentials = ProfileCredentialsProvider.create("uploads");

        DataWarehouseClient dw = DataWarehouseClient.builder()
            .cell(Cell.NG)
            .credentialsProvider(credentials)
            .build();
        IntelligenceClient ai = IntelligenceClient.builder()
            .cell(Cell.NG)
            .credentialsProvider(credentials)
            .build();
        DbaasClient db = DbaasClient.builder()
            .cell(Cell.NG)
            .credentialsProvider(credentials)
            .organisationId("7d3c1a2e-5b6f-4c8d-9e0a-1b2c3d4e5f60") // your organisation's ID, sent as Corra-Organisation
            .build();
        // snippet-end:client-explicit
        dw.close();
        ai.close();
        db.close();

        // snippet-start:config-code
        DataWarehouseClient configured = DataWarehouseClient.builder()
            .cell(Cell.NG)
            .overrideConfiguration(c -> c
                .retryPolicy(RetryPolicy.builder().maxAttempts(5).maxBackoff(Duration.ofSeconds(20)).build())
                .apiCallAttemptTimeout(Duration.ofSeconds(60))
                .apiCallTimeout(Duration.ofMinutes(5))
                .applicationId("loans-nightly-export"))
            .httpClient(HttpClient.newBuilder()          // your own client: a proxy, a corporate trust store (sslContext)
                .connectTimeout(Duration.ofSeconds(10))
                .proxy(ProxySelector.of(new InetSocketAddress("proxy.example.internal", 3128)))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build())
            .build();
        // snippet-end:config-code
        configured.close();
    }
}
