package co.timefiber.corra.services.datawarehouse.transfer;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.Checksums;
import co.timefiber.corra.services.datawarehouse.DataWarehouseClient;
import co.timefiber.corra.services.datawarehouse.TestSupport;
import co.timefiber.corra.services.datawarehouse.model.CompleteUploadResponse;
import co.timefiber.corra.services.datawarehouse.model.ValidationFailedException;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

class FileDropTransferManagerTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @TempDir
    Path dir;

    static final int PART = 1024;
    static final String BASE = "/api/public/dw/v1/uploads";

    byte[] content;
    Path file;

    @BeforeEach
    void setUp() throws Exception {
        content = new byte[PART * 4 + 404]; // 5 parts, the last one short
        new Random(7).nextBytes(content);
        byte[] header = "account_id,amount\n".getBytes();
        System.arraycopy(header, 0, content, 0, header.length);
        file = dir.resolve("loans-2026-12-16.csv");
        Files.write(file, content);
        TestSupport.stubToken(wm, "tok-1");
    }

    static String upload(String status, int size) {
        return "{\"upload_id\":\"upl_T1\",\"folder\":\"loans-daily\",\"file_name\":\"loans-2026-12-16.csv\",\"status\":\"" + status + "\","
                + "\"size_bytes\":" + size + ",\"part_size_bytes\":" + PART + ",\"parts_total\":5,\"parts_received\":0,"
                + "\"created_at\":\"2026-12-16T10:00:00Z\",\"expires_at\":\"2026-12-17T10:00:00Z\",\"load\":{\"status\":\"none\"}}";
    }

    void stubCreateAndComplete() {
        wm.stubFor(post(urlEqualTo(BASE)).willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody(upload("uploading", content.length))));
        wm.stubFor(post(urlEqualTo(BASE + "/upl_T1/complete")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody(upload("uploaded", content.length))));
        wm.stubFor(get(urlEqualTo(BASE + "/upl_T1")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody(upload("uploading", content.length))));
    }

    void stubPartsOk() {
        wm.stubFor(put(urlPathMatching(BASE + "/upl_T1/parts/[0-9]+")).atPriority(5).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody("{\"upload_id\":\"upl_T1\",\"part_number\":1,\"size_bytes\":1024,\"sha256\":\"x\",\"parts_received\":1}")));
    }

    byte[] slice(int part) {
        int from = (part - 1) * PART;
        return Arrays.copyOfRange(content, from, Math.min(content.length, from + PART));
    }

    static int partOf(LoggedRequest r) {
        String u = r.getUrl();
        return Integer.parseInt(u.substring(u.lastIndexOf('/') + 1));
    }

    @Test
    void uploadsEveryPartInParallelWithItsSha256() throws Exception {
        stubCreateAndComplete();
        stubPartsOk();
        List<TransferProgress> seen = new CopyOnWriteArrayList<>();
        TransferListener listener = new TransferListener() {
            @Override
            public void bytesTransferred(UploadFileRequest request, TransferProgress progress) {
                seen.add(progress);
            }
        };
        try (DataWarehouseClient dw = TestSupport.client(wm);
             FileDropTransferManager tm = FileDropTransferManager.builder().client(dw).maxConcurrency(3).build()) {
            FileUpload up = tm.upload(UploadFileRequest.builder().folder("loans-daily").source(file).addTransferListener(listener).build());
            CompletedFileUpload done = up.completionFuture().join();
            assertEquals("upl_T1", done.uploadId());
            assertEquals(1.0, up.progress().ratioTransferred(), 1e-9);
            assertEquals(5, up.progress().partsCompleted());
        }
        assertEquals(5, seen.size());
        wm.verify(postRequestedFor(urlEqualTo(BASE))
                .withRequestBody(matchingJsonPath("$.sha256", equalTo(Checksums.sha256Hex(content))))
                .withRequestBody(matchingJsonPath("$.size_bytes", equalTo(String.valueOf(content.length))))
                .withRequestBody(matchingJsonPath("$.file_name", equalTo("loans-2026-12-16.csv"))));
        List<LoggedRequest> parts = wm.findAll(putRequestedFor(urlPathMatching(BASE + "/upl_T1/parts/[0-9]+")));
        assertEquals(5, parts.size());
        for (LoggedRequest r : parts) {
            int n = partOf(r);
            assertTrue(Arrays.equals(slice(n), r.getBody()), "part " + n + " bytes");
            assertEquals(Checksums.sha256Hex(slice(n)), r.getHeader("x-corra-content-sha256"));
            assertEquals("application/octet-stream", r.getHeader("Content-Type"));
        }
        wm.verify(1, postRequestedFor(urlEqualTo(BASE + "/upl_T1/complete")));
    }

    @Test
    void aFailedUploadResumesFromItsCheckpointWithoutResendingConfirmedParts() throws Exception {
        stubCreateAndComplete();
        stubPartsOk();
        wm.stubFor(put(urlEqualTo(BASE + "/upl_T1/parts/3")).atPriority(1).willReturn(aResponse().withStatus(422)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error\":{\"code\":\"VALIDATION_FAILED\",\"message\":\"temporary test failure\",\"details\":{}}}")));
        Path checkpoint = dir.resolve("loans.corra-upload");
        UploadFileRequest req = UploadFileRequest.builder().folder("loans-daily").source(file).checkpointFile(checkpoint).build();
        try (DataWarehouseClient dw = TestSupport.client(wm);
             FileDropTransferManager tm = FileDropTransferManager.builder().client(dw).maxConcurrency(1).build()) {
            CompletionException e = assertThrows(CompletionException.class, () -> tm.upload(req).completionFuture().join());
            assertTrue(e.getCause() instanceof ValidationFailedException, String.valueOf(e.getCause()));
        }
        wm.verify(0, postRequestedFor(urlEqualTo(BASE + "/upl_T1/abort")));
        assertTrue(Files.isRegularFile(checkpoint));
        ResumableFileUpload state = ResumableFileUpload.readFrom(checkpoint);
        assertEquals("upl_T1", state.uploadId());
        assertEquals(new HashSet<>(Arrays.asList(1, 2)), state.completedParts());
        assertFalse(state.toJson().contains(TestSupport.SECRET));

        // The part works again: run the same request; it resumes from the checkpoint.
        wm.resetRequests();
        wm.removeStub(wm.getStubMappings().stream().filter(s -> s.getPriority() != null && s.getPriority() == 1).findFirst().get());
        try (DataWarehouseClient dw = TestSupport.client(wm);
             FileDropTransferManager tm = FileDropTransferManager.create(dw)) {
            CompleteUploadResponse r = tm.uploadFile(req);
            assertEquals("uploaded", r.statusAsString());
        }
        Set<Integer> resent = new HashSet<>();
        for (LoggedRequest r : wm.findAll(putRequestedFor(urlPathMatching(BASE + "/upl_T1/parts/[0-9]+")))) {
            resent.add(partOf(r));
        }
        assertEquals(new HashSet<>(Arrays.asList(3, 4, 5)), resent);
        wm.verify(0, postRequestedFor(urlEqualTo(BASE)));
        assertFalse(Files.exists(checkpoint), "the checkpoint is deleted once complete");
    }

    @Test
    void partsCorraReportsMissingAreSentAgain() throws Exception {
        stubPartsOk();
        wm.stubFor(post(urlEqualTo(BASE)).willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody(upload("uploading", content.length))));
        wm.stubFor(post(urlEqualTo(BASE + "/upl_T1/complete")).inScenario("c").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(409).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":\"UPLOAD_INCOMPLETE\",\"message\":\"missing\",\"details\":{\"missing_parts\":[2]}}}"))
                .willSetStateTo("ok"));
        wm.stubFor(post(urlEqualTo(BASE + "/upl_T1/complete")).inScenario("c").whenScenarioStateIs("ok")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(upload("uploaded", content.length))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(), file);
        }
        List<Integer> sent = new ArrayList<>();
        for (LoggedRequest r : wm.findAll(putRequestedFor(urlPathMatching(BASE + "/upl_T1/parts/[0-9]+")))) {
            sent.add(partOf(r));
        }
        assertEquals(6, sent.size());
        assertEquals(2, sent.stream().filter(p -> p == 2).count());
    }

    @Test
    void withoutACheckpointAFailedUploadIsAborted() {
        stubCreateAndComplete();
        stubPartsOk();
        wm.stubFor(put(urlEqualTo(BASE + "/upl_T1/parts/2")).atPriority(1).willReturn(aResponse().withStatus(422)
                .withBody("{\"error\":{\"code\":\"VALIDATION_FAILED\",\"message\":\"bad part\",\"details\":{}}}")));
        wm.stubFor(post(urlEqualTo(BASE + "/upl_T1/abort")).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody(upload("aborted", content.length))));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            assertThrows(ValidationFailedException.class,
                    () -> dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(), file));
        }
        wm.verify(1, postRequestedFor(urlEqualTo(BASE + "/upl_T1/abort")));
        wm.verify(0, postRequestedFor(urlEqualTo(BASE + "/upl_T1/complete")));
    }

    @Test
    void aDamagedPartIsSentAgain() {
        stubCreateAndComplete();
        stubPartsOk();
        wm.stubFor(put(urlEqualTo(BASE + "/upl_T1/parts/4")).atPriority(1).inScenario("damaged").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":\"CHECKSUM_MISMATCH\",\"message\":\"damaged\",\"details\":{\"part_number\":4}}}"))
                .willSetStateTo("ok"));
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(), file);
        }
        wm.verify(2, putRequestedFor(urlEqualTo(BASE + "/upl_T1/parts/4")));
        wm.verify(1, postRequestedFor(urlEqualTo(BASE + "/upl_T1/complete")));
    }

    @Test
    void notCsvIsRefusedBeforeSending() throws Exception {
        Path txt = dir.resolve("loans.txt");
        Files.write(txt, content);
        try (DataWarehouseClient dw = TestSupport.client(wm)) {
            CorraClientException e = assertThrows(CorraClientException.class,
                    () -> dw.uploadFile(UploadFileRequest.builder().folder("loans-daily").build(), txt));
            assertTrue(e.getMessage().contains("CSV"));
        }
        wm.verify(0, postRequestedFor(urlEqualTo(BASE)));
    }

    @Test
    void aChangedFileIsNeverResumed() throws Exception {
        stubCreateAndComplete();
        stubPartsOk();
        ResumableFileUpload state = new ResumableFileUpload("upl_T1", file.toString(), "loans-daily", "loans-2026-12-16.csv",
                content.length + 1L, 1L, PART, 5, new java.util.TreeSet<>(Arrays.asList(1)), null);
        try (DataWarehouseClient dw = TestSupport.client(wm);
             FileDropTransferManager tm = FileDropTransferManager.create(dw)) {
            CompletionException e = assertThrows(CompletionException.class, () -> tm.resumeUpload(state).completionFuture().join());
            assertTrue(e.getCause().getMessage().contains("changed"));
        }
    }
}
