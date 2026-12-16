package co.timefiber.corra.services.datawarehouse.transfer;

import co.timefiber.corra.core.RequestBody;
import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.exception.CorraException;
import co.timefiber.corra.core.internal.Checksums;
import co.timefiber.corra.core.internal.CorraLog;
import co.timefiber.corra.services.datawarehouse.DataWarehouseClient;
import co.timefiber.corra.services.datawarehouse.model.ChecksumMismatchException;
import co.timefiber.corra.services.datawarehouse.model.CompleteUploadResponse;
import co.timefiber.corra.services.datawarehouse.model.CreateUploadResponse;
import co.timefiber.corra.services.datawarehouse.model.GetUploadResponse;
import co.timefiber.corra.services.datawarehouse.model.UploadIncompleteException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Uploads files into Corra Data Warehouse secure file drops, like the Amazon S3 TransferManager:
 * the file is split into the parts Corra asks for (8 MiB), the parts are sent in parallel, each
 * with its SHA-256 (Corra checks every part on arrival), progress is reported to listeners, and an
 * interrupted upload can be resumed without sending the confirmed parts again.
 *
 * <pre>{@code
 * try (DataWarehouseClient dw = DataWarehouseClient.create();
 *      FileDropTransferManager tm = FileDropTransferManager.builder().client(dw).maxConcurrency(4).build()) {
 *     FileUpload upload = tm.upload(UploadFileRequest.builder()
 *         .folder("loans-daily")
 *         .source(Paths.get("exports/loans-2026-12-16.csv"))
 *         .checkpointFile(Paths.get("exports/loans-2026-12-16.csv.corra-upload"))
 *         .addTransferListener(LoggingTransferListener.create())
 *         .build());
 *     CompletedFileUpload done = upload.completionFuture().join();
 *     System.out.println(done.uploadId());
 * }
 * }</pre>
 *
 * <p>Each part call is retried by the client (network errors, 429, 5xx); a part sent again replaces
 * the earlier copy, so retries are safe. If a part still fails, the upload stops. With a checkpoint
 * file it stays open so the same request resumes it (within 24 hours); without one it is aborted, so
 * a half-sent file is never loaded. The manager is thread-safe; close it to stop its threads (it does
 * not close the client).
 */
public final class FileDropTransferManager implements AutoCloseable {
    private static final CorraLog LOG = CorraLog.get("co.timefiber.corra.transfer");
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024 * 1024;

    private final DataWarehouseClient client;
    private final ExecutorService parts;
    private final boolean ownsParts;
    private final ExecutorService orchestration;

    private FileDropTransferManager(Builder b) {
        this.client = Objects.requireNonNull(b.client, "client");
        if (b.executor != null) {
            this.parts = b.executor;
            this.ownsParts = false;
        } else {
            this.parts = Executors.newFixedThreadPool(b.maxConcurrency, threads("corra-transfer-part-"));
            this.ownsParts = true;
        }
        this.orchestration = Executors.newCachedThreadPool(threads("corra-transfer-"));
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @param client the client to upload with
     * @return a manager with 4 parallel parts
     */
    public static FileDropTransferManager create(DataWarehouseClient client) {
        return builder().client(client).build();
    }

    private static ThreadFactory threads(String prefix) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, prefix + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * Starts uploading a file. If the request names a checkpoint file that describes the same source,
     * the upload resumes from it.
     *
     * @param request what to upload and where
     * @return the upload in progress
     */
    public FileUpload upload(UploadFileRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.folder() == null || request.folder().isEmpty()) {
            throw new CorraClientException("UploadFileRequest: folder is required.");
        }
        if (request.source() == null) {
            throw new CorraClientException("UploadFileRequest: source is required.");
        }
        Path cp = request.checkpointFile();
        if (cp != null && Files.isRegularFile(cp)) {
            ResumableFileUpload state = ResumableFileUpload.readFrom(cp);
            if (sameSource(state, request.source())) {
                LOG.info("Resuming upload {} of {} from {}", state.uploadId(), request.source(), cp);
                return start(request, state);
            }
            LOG.info("Checkpoint {} describes another file or version; starting a new upload", cp);
        }
        return start(request, null);
    }

    /**
     * Resumes an upload from its saved state. The source file must be unchanged.
     *
     * @param state the state from {@link FileUpload#pause()} or a checkpoint file
     * @param listeners progress listeners
     * @return the upload in progress
     */
    public FileUpload resumeUpload(ResumableFileUpload state, TransferListener... listeners) {
        Objects.requireNonNull(state, "state");
        UploadFileRequest.Builder b = UploadFileRequest.builder().folder(state.folder()).source(state.source())
                .fileName(state.fileName()).transferListeners(listeners);
        return start(b.build(), state);
    }

    /**
     * Uploads a file and waits for it.
     *
     * @param request what to upload and where
     * @return Corra's answer to CompleteUpload
     * @throws CorraException the failure, unwrapped
     */
    public CompleteUploadResponse uploadFile(UploadFileRequest request) {
        try {
            return upload(request).completionFuture().join().response();
        } catch (CompletionException e) {
            throw unwrap(e);
        }
    }

    static RuntimeException unwrap(CompletionException e) {
        Throwable c = e.getCause();
        if (c instanceof RuntimeException) {
            return (RuntimeException) c;
        }
        return new CorraClientException("Upload failed: " + c, c);
    }

    private static boolean sameSource(ResumableFileUpload s, Path source) {
        try {
            return s.source().toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize())
                    && Files.size(source) == s.sizeBytes()
                    && Files.getLastModifiedTime(source).toMillis() == s.lastModifiedMillis();
        } catch (IOException e) {
            return false;
        }
    }

    private FileUpload start(UploadFileRequest request, ResumableFileUpload resume) {
        Transfer t = new Transfer(request, resume);
        t.future = CompletableFuture.supplyAsync(t::run, orchestration);
        return t;
    }

    /** One upload. */
    private final class Transfer implements FileUpload {
        private final UploadFileRequest request;
        private final AtomicBoolean paused = new AtomicBoolean();
        private final AtomicReference<ResumableFileUpload> state = new AtomicReference<>();
        private final SortedSet<Integer> done = new TreeSet<>();
        private final List<Future<?>> inFlight = new ArrayList<>();
        private volatile long totalBytes;
        private volatile CompletableFuture<CompletedFileUpload> future;

        Transfer(UploadFileRequest request, ResumableFileUpload resume) {
            this.request = request;
            if (resume != null) {
                state.set(resume);
                done.addAll(resume.completedParts());
                totalBytes = resume.sizeBytes();
            }
        }

        @Override
        public CompletableFuture<CompletedFileUpload> completionFuture() {
            return future;
        }

        @Override
        public TransferProgress progress() {
            ResumableFileUpload s = state.get();
            synchronized (done) {
                if (s == null) {
                    return new TransferProgress(totalBytes, 0, 0, 0);
                }
                long bytes = 0;
                for (int p : done) {
                    bytes += partLength(s, p);
                }
                return new TransferProgress(s.sizeBytes(), bytes, s.partsTotal(), done.size());
            }
        }

        @Override
        public ResumableFileUpload pause() {
            paused.set(true);
            synchronized (inFlight) {
                for (Future<?> f : inFlight) {
                    f.cancel(false);
                }
            }
            return snapshot();
        }

        private ResumableFileUpload snapshot() {
            ResumableFileUpload s = state.get();
            if (s == null) {
                return null;
            }
            synchronized (done) {
                return s.withCompleted(new TreeSet<>(done));
            }
        }

        CompletedFileUpload run() {
            try {
                CompletedFileUpload r = doRun();
                Path cp = request.checkpointFile();
                if (cp != null) {
                    Files.deleteIfExists(cp);
                }
                for (TransferListener l : request.transferListeners()) {
                    safe(() -> l.transferComplete(request, progress()));
                }
                return r;
            } catch (Throwable e) {
                Throwable err = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                abortUnlessResumable(err);
                for (TransferListener l : request.transferListeners()) {
                    safe(() -> l.transferFailed(request, progress(), err));
                }
                if (err instanceof CancellationException) {
                    throw (CancellationException) err;
                }
                if (err instanceof RuntimeException) {
                    throw new CompletionException(err);
                }
                throw new CompletionException(new CorraClientException("Upload of " + request.source() + " failed: " + err, err));
            }
        }

        /**
         * Without a checkpoint file nothing can resume the upload, so it is aborted (its parts are deleted and a
         * half-sent file is never loaded). With one, or after pause(), it stays open for 24 hours to resume.
         */
        private void abortUnlessResumable(Throwable err) {
            ResumableFileUpload s = state.get();
            if (s == null || request.checkpointFile() != null || paused.get() || err instanceof CancellationException) {
                return;
            }
            try {
                client.abortUpload(r -> r.uploadId(s.uploadId()));
                LOG.debug("Aborted upload {} after: {}", s.uploadId(), err.toString());
            } catch (RuntimeException abortFailed) {
                LOG.warn("Could not abort upload {} (Corra aborts it after 24 hours): {}", s.uploadId(), abortFailed.toString());
            }
        }

        private CompletedFileUpload doRun() throws IOException {
            Path source = request.source();
            if (!Files.isRegularFile(source)) {
                throw new CorraClientException("Not a file: " + source);
            }
            long size = Files.size(source);
            long modified = Files.getLastModifiedTime(source).toMillis();
            totalBytes = size;
            ResumableFileUpload s = state.get();
            if (s != null) {
                if (s.sizeBytes() != size || s.lastModifiedMillis() != modified) {
                    throw new CorraClientException(source + " changed since upload " + s.uploadId()
                            + " started: start a new upload instead of resuming.");
                }
                GetUploadResponse current = client.getUpload(r -> r.uploadId(s.uploadId()));
                if ("uploaded".equals(current.statusAsString())) {
                    return new CompletedFileUpload(client.completeUpload(r -> r.uploadId(s.uploadId())));
                }
                if (!"uploading".equals(current.statusAsString())) {
                    throw new CorraClientException("Upload " + s.uploadId() + " is " + current.statusAsString()
                            + " and cannot be resumed: start a new upload.");
                }
            } else {
                String name = request.fileName() != null ? request.fileName() : source.getFileName().toString();
                if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
                    throw new CorraClientException("Corra Data Warehouse file drops take CSV files: '" + name + "' does not end .csv.");
                }
                if (size == 0) {
                    throw new CorraClientException(source + " is empty.");
                }
                if (size > MAX_FILE_BYTES) {
                    throw new CorraClientException(source + " is larger than 5 GiB, the most a file drop takes.");
                }
                String sha = request.computeFileSha256() ? fileSha256(source) : null;
                CreateUploadResponse created = client.createUpload(r -> r.folder(request.folder()).fileName(name).sizeBytes(size)
                        .sha256(sha).contentType(request.contentType()));
                ResumableFileUpload fresh = new ResumableFileUpload(created.uploadId(), source.toString(), created.folder(),
                        created.fileName(), size, modified, created.partSizeBytes(), created.partsTotal().intValue(), new TreeSet<>(), sha);
                state.set(fresh);
                checkpoint();
                LOG.debug("Created upload {} for {}: {} parts of {} bytes", created.uploadId(), source, created.partsTotal(),
                        created.partSizeBytes());
            }
            for (TransferListener l : request.transferListeners()) {
                safe(() -> l.transferInitiated(request, progress()));
            }
            ResumableFileUpload st = state.get();
            List<Integer> todo = new ArrayList<>();
            for (int p = 1; p <= st.partsTotal(); p++) {
                if (!done.contains(p)) {
                    todo.add(p);
                }
            }
            for (int round = 0; ; round++) {
                sendParts(st, todo);
                try {
                    return new CompletedFileUpload(client.completeUpload(r -> r.uploadId(st.uploadId())));
                } catch (UploadIncompleteException e) {
                    // Corra is missing parts (for example a checkpoint written just before a part was lost): send them again.
                    List<Integer> missing = missingParts(e);
                    if (round >= 2 || missing.isEmpty()) {
                        throw e;
                    }
                    synchronized (done) {
                        done.removeAll(missing);
                    }
                    todo = missing;
                }
            }
        }

        private void sendParts(ResumableFileUpload st, List<Integer> todo) {
            List<Future<?>> mine = new ArrayList<>();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            for (int p : todo) {
                final int part = p;
                Future<?> f = parts.submit(() -> {
                    if (paused.get() || failure.get() != null) {
                        return;
                    }
                    try {
                        sendPart(st, part);
                    } catch (Throwable e) {
                        failure.compareAndSet(null, e);
                    }
                });
                mine.add(f);
                synchronized (inFlight) {
                    inFlight.add(f);
                }
            }
            for (Future<?> f : mine) {
                try {
                    f.get();
                } catch (CancellationException e) {
                    // paused
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    paused.set(true);
                } catch (java.util.concurrent.ExecutionException e) {
                    failure.compareAndSet(null, e.getCause());
                }
            }
            synchronized (inFlight) {
                inFlight.removeAll(mine);
            }
            if (failure.get() != null) {
                Throwable t = failure.get();
                if (t instanceof RuntimeException) {
                    throw (RuntimeException) t;
                }
                throw new CorraClientException("A part failed: " + t, t);
            }
            if (paused.get()) {
                throw new CancellationException("Upload " + st.uploadId() + " paused; resume it with resumeUpload(...)");
            }
        }

        private void sendPart(ResumableFileUpload st, int part) throws IOException {
            long offset = (part - 1L) * st.partSizeBytes();
            int len = (int) partLength(st, part);
            byte[] buf = new byte[len];
            try (FileChannel ch = FileChannel.open(request.source(), StandardOpenOption.READ)) {
                ByteBuffer bb = ByteBuffer.wrap(buf);
                long pos = offset;
                while (bb.hasRemaining()) {
                    int n = ch.read(bb, pos);
                    if (n < 0) {
                        throw new CorraClientException(request.source() + " is shorter than when the upload started.");
                    }
                    pos += n;
                }
            }
            String sha = Checksums.sha256Hex(buf);
            for (int attempt = 1; ; attempt++) {
                try {
                    client.uploadPart(r -> r.uploadId(st.uploadId()).partNumber(part).xCorraContentSha256(sha), RequestBody.fromBytes(buf));
                    break;
                } catch (ChecksumMismatchException e) {
                    // The part changed on the way: send it again (a part sent again replaces the earlier copy).
                    if (attempt >= 3) {
                        throw e;
                    }
                    LOG.debug("Part {} of upload {} arrived damaged; sending it again", part, st.uploadId());
                }
            }
            synchronized (done) {
                done.add(part);
            }
            checkpoint();
            TransferProgress pr = progress();
            for (TransferListener l : request.transferListeners()) {
                safe(() -> l.bytesTransferred(request, pr));
            }
        }

        private void checkpoint() {
            Path cp = request.checkpointFile();
            if (cp == null) {
                return;
            }
            ResumableFileUpload snap = snapshot();
            if (snap != null) {
                synchronized (this) {
                    snap.writeTo(cp);
                }
            }
        }
    }

    private static long partLength(ResumableFileUpload s, int part) {
        long offset = (part - 1L) * s.partSizeBytes();
        return Math.max(0, Math.min(s.partSizeBytes(), s.sizeBytes() - offset));
    }

    @SuppressWarnings("unchecked")
    private static List<Integer> missingParts(UploadIncompleteException e) {
        List<Integer> out = new ArrayList<>();
        Object m = e.details().get("missing_parts");
        if (m instanceof List) {
            for (Object o : (List<Object>) m) {
                if (o instanceof Number) {
                    out.add(((Number) o).intValue());
                }
            }
        }
        return out;
    }

    private static String fileSha256(Path source) throws IOException {
        MessageDigest d = Checksums.sha256();
        byte[] buf = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(source)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                d.update(buf, 0, n);
            }
        }
        return Checksums.hex(d.digest());
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            LOG.warn("A transfer listener failed: {}", e.toString());
        }
    }

    /** Stops the manager's threads (uploads in progress are interrupted). Does not close the client. */
    @Override
    public void close() {
        orchestration.shutdownNow();
        if (ownsParts) {
            parts.shutdownNow();
        }
    }

    /** Builds a {@link FileDropTransferManager}. */
    public static final class Builder {
        private DataWarehouseClient client;
        private int maxConcurrency = 4;
        private ExecutorService executor;

        private Builder() {
        }

        /**
         * @param v the client to upload with (required)
         * @return this
         */
        public Builder client(DataWarehouseClient v) {
            this.client = v;
            return this;
        }

        /**
         * @param v how many parts to send at once (default 4; each holds one part, 8 MiB, in memory)
         * @return this
         */
        public Builder maxConcurrency(int v) {
            if (v < 1) {
                throw new IllegalArgumentException("maxConcurrency must be at least 1");
            }
            this.maxConcurrency = v;
            return this;
        }

        /**
         * @param v an executor for the part uploads (not shut down by the manager); overrides maxConcurrency
         * @return this
         */
        public Builder executor(ExecutorService v) {
            this.executor = v;
            return this;
        }

        /** @return the manager */
        public FileDropTransferManager build() {
            return new FileDropTransferManager(this);
        }
    }
}
