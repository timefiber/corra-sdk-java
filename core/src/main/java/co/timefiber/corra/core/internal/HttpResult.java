package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.ResponseMetadata;
import java.util.List;
import java.util.Map;

/** A successful HTTP answer. */
public final class HttpResult {
    private final int statusCode;
    private final Map<String, List<String>> headers;
    private final byte[] body;
    private final ResponseMetadata metadata;

    /**
     * @param statusCode status
     * @param headers headers
     * @param body body bytes
     */
    public HttpResult(int statusCode, Map<String, List<String>> headers, byte[] body) {
        this.statusCode = statusCode;
        this.headers = headers;
        this.body = body == null ? new byte[0] : body;
        this.metadata = ResponseMetadata.of(statusCode, Headers.requestId(headers), headers);
    }

    /** @return the status */
    public int statusCode() { return statusCode; }
    /** @return the headers */
    public Map<String, List<String>> headers() { return headers; }
    /** @return the body */
    public byte[] body() { return body; }
    /** @return true if the body is empty or blank */
    public boolean bodyIsEmpty() {
        for (byte b : body) {
            if (!Character.isWhitespace(b)) {
                return false;
            }
        }
        return true;
    }
    /** @return the metadata */
    public ResponseMetadata metadata() { return metadata; }
}
