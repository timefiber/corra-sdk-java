package co.timefiber.corra.core;

/** The base of every Corra operation's response. */
public abstract class CorraResponse {
    private final ResponseMetadata responseMetadata;

    /** @param responseMetadata the metadata, or null for none */
    protected CorraResponse(ResponseMetadata responseMetadata) {
        this.responseMetadata = responseMetadata == null ? ResponseMetadata.empty() : responseMetadata;
    }

    /** @return the request id, HTTP status and headers of the exchange that produced this response */
    public ResponseMetadata responseMetadata() {
        return responseMetadata;
    }
}
