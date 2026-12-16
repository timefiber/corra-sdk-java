package co.timefiber.corra.services.datawarehouse.transfer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What to upload, and where: a local CSV file into a drop folder.
 *
 * <pre>{@code
 * UploadFileRequest.builder()
 *     .folder("loans-daily")
 *     .source(Paths.get("exports/loans-2026-12-16.csv"))
 *     .checkpointFile(Paths.get("exports/loans-2026-12-16.csv.corra-upload"))  // resume after a crash
 *     .addTransferListener(LoggingTransferListener.create())
 *     .build();
 * }</pre>
 */
public final class UploadFileRequest {
    private final String folder;
    private final Path source;
    private final String fileName;
    private final String contentType;
    private final Path checkpointFile;
    private final boolean computeFileSha256;
    private final List<TransferListener> transferListeners;

    private UploadFileRequest(Builder b) {
        this.folder = b.folder;
        this.source = b.source;
        this.fileName = b.fileName;
        this.contentType = b.contentType;
        this.checkpointFile = b.checkpointFile;
        this.computeFileSha256 = b.computeFileSha256;
        this.transferListeners = Collections.unmodifiableList(new ArrayList<>(b.transferListeners));
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /** @return a builder with these values */
    public Builder toBuilder() {
        Builder b = new Builder().folder(folder).source(source).fileName(fileName).contentType(contentType)
                .checkpointFile(checkpointFile).computeFileSha256(computeFileSha256);
        b.transferListeners.addAll(transferListeners);
        return b;
    }

    /** @return the drop folder */
    public String folder() { return folder; }
    /** @return the local file */
    public Path source() { return source; }
    /** @return the name to keep the file under (default: the source's name) */
    public String fileName() { return fileName; }
    /** @return the content type (default text/csv) */
    public String contentType() { return contentType; }
    /** @return where progress is saved for resuming, or null */
    public Path checkpointFile() { return checkpointFile; }
    /** @return whether the whole file's SHA-256 is computed and recorded with the upload (default true) */
    public boolean computeFileSha256() { return computeFileSha256; }
    /** @return the progress listeners */
    public List<TransferListener> transferListeners() { return transferListeners; }

    /** Builds an {@link UploadFileRequest}. */
    public static final class Builder {
        private String folder;
        private Path source;
        private String fileName;
        private String contentType;
        private Path checkpointFile;
        private boolean computeFileSha256 = true;
        private final List<TransferListener> transferListeners = new ArrayList<>();

        private Builder() {
        }

        /**
         * @param v the drop folder (one the access key may upload into)
         * @return this
         */
        public Builder folder(String v) { this.folder = v; return this; }
        /**
         * @param v the local CSV file
         * @return this
         */
        public Builder source(Path v) { this.source = v; return this; }
        /**
         * @param v the name to keep the file under; must end .csv
         * @return this
         */
        public Builder fileName(String v) { this.fileName = v; return this; }
        /**
         * @param v the content type
         * @return this
         */
        public Builder contentType(String v) { this.contentType = v; return this; }
        /**
         * Saves progress to this file after every part. If the file exists when an upload starts and
         * describes the same source (same size and modification time), the upload resumes from it.
         * It is deleted when the upload completes.
         *
         * @param v the checkpoint file
         * @return this
         */
        public Builder checkpointFile(Path v) { this.checkpointFile = v; return this; }
        /**
         * @param v whether to compute the whole file's SHA-256 first (one extra read of the file)
         * @return this
         */
        public Builder computeFileSha256(boolean v) { this.computeFileSha256 = v; return this; }
        /**
         * @param v a progress listener
         * @return this
         */
        public Builder addTransferListener(TransferListener v) { this.transferListeners.add(Objects.requireNonNull(v)); return this; }
        /**
         * @param v progress listeners (replacing any added)
         * @return this
         */
        public Builder transferListeners(TransferListener... v) {
            this.transferListeners.clear();
            this.transferListeners.addAll(Arrays.asList(v));
            return this;
        }

        /** @return the request */
        public UploadFileRequest build() {
            return new UploadFileRequest(this);
        }
    }
}
