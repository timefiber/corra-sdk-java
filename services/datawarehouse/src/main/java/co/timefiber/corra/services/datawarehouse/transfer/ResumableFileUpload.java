package co.timefiber.corra.services.datawarehouse.transfer;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.Json;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Everything needed to resume an upload: its id, the source file (with its size and modification
 * time, so a changed file is never resumed) and the parts Corra has confirmed. It holds no
 * credentials. Save it with {@link #writeTo(Path)}; resume with
 * {@link FileDropTransferManager#resumeUpload(ResumableFileUpload, TransferListener...)}. Corra aborts an upload not
 * completed within 24 hours, after which it cannot be resumed.
 */
public final class ResumableFileUpload {
    private final String uploadId;
    private final String source;
    private final String folder;
    private final String fileName;
    private final long sizeBytes;
    private final long lastModifiedMillis;
    private final long partSizeBytes;
    private final int partsTotal;
    private final SortedSet<Integer> completedParts;
    private final String fileSha256;

    @JsonCreator
    ResumableFileUpload(@JsonProperty("upload_id") String uploadId, @JsonProperty("source") String source,
            @JsonProperty("folder") String folder, @JsonProperty("file_name") String fileName,
            @JsonProperty("size_bytes") long sizeBytes, @JsonProperty("last_modified_millis") long lastModifiedMillis,
            @JsonProperty("part_size_bytes") long partSizeBytes, @JsonProperty("parts_total") int partsTotal,
            @JsonProperty("completed_parts") SortedSet<Integer> completedParts, @JsonProperty("file_sha256") String fileSha256) {
        this.uploadId = uploadId;
        this.source = source;
        this.folder = folder;
        this.fileName = fileName;
        this.sizeBytes = sizeBytes;
        this.lastModifiedMillis = lastModifiedMillis;
        this.partSizeBytes = partSizeBytes;
        this.partsTotal = partsTotal;
        this.completedParts = Collections.unmodifiableSortedSet(new TreeSet<>(completedParts == null ? Collections.<Integer>emptySet() : completedParts));
        this.fileSha256 = fileSha256;
    }

    ResumableFileUpload withCompleted(SortedSet<Integer> parts) {
        return new ResumableFileUpload(uploadId, source, folder, fileName, sizeBytes, lastModifiedMillis, partSizeBytes, partsTotal,
                parts, fileSha256);
    }

    /** @return the upload's id */
    @JsonProperty("upload_id")
    public String uploadId() { return uploadId; }
    /** @return the local file */
    public Path source() { return Paths.get(source); }
    @JsonProperty("source")
    String sourceText() { return source; }
    /** @return the drop folder */
    @JsonProperty("folder")
    public String folder() { return folder; }
    /** @return the name the file is kept under */
    @JsonProperty("file_name")
    public String fileName() { return fileName; }
    /** @return the file's size when the upload started */
    @JsonProperty("size_bytes")
    public long sizeBytes() { return sizeBytes; }
    /** @return the file's modification time when the upload started */
    @JsonProperty("last_modified_millis")
    public long lastModifiedMillis() { return lastModifiedMillis; }
    /** @return the part size Corra chose */
    @JsonProperty("part_size_bytes")
    public long partSizeBytes() { return partSizeBytes; }
    /** @return the number of parts */
    @JsonProperty("parts_total")
    public int partsTotal() { return partsTotal; }
    /** @return the parts Corra confirmed */
    @JsonProperty("completed_parts")
    public SortedSet<Integer> completedParts() { return completedParts; }
    /** @return the whole file's SHA-256, or null */
    @JsonProperty("file_sha256")
    public String fileSha256() { return fileSha256; }

    /** @return this state as JSON */
    public String toJson() {
        try {
            return Json.mapper().writeValueAsString(this);
        } catch (IOException e) {
            throw new CorraClientException("Cannot write the upload state", e);
        }
    }

    /**
     * @param json what {@link #toJson()} wrote
     * @return the state
     */
    public static ResumableFileUpload fromJson(String json) {
        try {
            return Json.mapper().readValue(json, ResumableFileUpload.class);
        } catch (IOException e) {
            throw new CorraClientException("Not an upload state: " + e.getMessage(), e);
        }
    }

    /**
     * Writes the state atomically (a temporary file, then a rename), readable only by its owner where the
     * file system allows.
     *
     * @param file the file
     */
    public void writeTo(Path file) {
        try {
            Path dir = file.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, toJson().getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new CorraClientException("Cannot write the upload state to " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param file a file {@link #writeTo(Path)} wrote
     * @return the state
     */
    public static ResumableFileUpload readFrom(Path file) {
        try {
            return fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new CorraClientException("Cannot read the upload state " + file + ": " + e.getMessage(), e);
        }
    }

    @Override
    public String toString() {
        return "ResumableFileUpload(" + uploadId + ", " + source + " -> " + folder + "/" + fileName + ", " + completedParts.size() + "/"
                + partsTotal + " parts)";
    }
}
