package co.timefiber.corra.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * The raw bytes of a request whose body is not JSON, for example one part of a file upload.
 * The bytes are held in memory (parts are at most a few MiB): to upload a file, use
 * {@code FileDropTransferManager}, which reads it part by part.
 */
public final class RequestBody {
    private final byte[] bytes;
    private final String contentType;

    private RequestBody(byte[] bytes, String contentType) {
        this.bytes = bytes;
        this.contentType = contentType;
    }

    /**
     * @param bytes the bytes (copied)
     * @return a body of {@code application/octet-stream}
     */
    public static RequestBody fromBytes(byte[] bytes) {
        return new RequestBody(Objects.requireNonNull(bytes, "bytes").clone(), "application/octet-stream");
    }

    /**
     * @param buffer the bytes from the buffer's position to its limit (copied; the buffer is not changed)
     * @return a body of {@code application/octet-stream}
     */
    public static RequestBody fromByteBuffer(ByteBuffer buffer) {
        ByteBuffer b = buffer.duplicate();
        byte[] out = new byte[b.remaining()];
        b.get(out);
        return new RequestBody(out, "application/octet-stream");
    }

    /**
     * @param text the text, sent as UTF-8
     * @return a body of {@code application/octet-stream}
     */
    public static RequestBody fromString(String text) {
        return new RequestBody(text.getBytes(StandardCharsets.UTF_8), "application/octet-stream");
    }

    /**
     * @param file a small file, read whole
     * @return a body of {@code application/octet-stream}
     */
    public static RequestBody fromFile(Path file) {
        try {
            return new RequestBody(Files.readAllBytes(file), "application/octet-stream");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    /** @return the number of bytes */
    public long contentLength() {
        return bytes.length;
    }

    /** @return the content type */
    public String contentType() {
        return contentType;
    }

    /**
     * For the SDK's HTTP layer.
     *
     * @return the bytes (not copied: do not change them)
     */
    public byte[] unsafeBytes() {
        return bytes;
    }
}
