package co.timefiber.corra.services.datawarehouse.transfer;

/**
 * Hears an upload's progress. Methods are called on the transfer's worker threads: keep them quick
 * and thread-safe. An exception thrown by a listener is logged and ignored.
 */
public interface TransferListener {
    /**
     * @param request the request
     * @param progress the progress (parts known once created)
     */
    default void transferInitiated(UploadFileRequest request, TransferProgress progress) {
    }

    /**
     * @param request the request
     * @param progress the progress after a part arrived
     */
    default void bytesTransferred(UploadFileRequest request, TransferProgress progress) {
    }

    /**
     * @param request the request
     * @param progress the final progress
     */
    default void transferComplete(UploadFileRequest request, TransferProgress progress) {
    }

    /**
     * @param request the request
     * @param progress the progress when it failed
     * @param error why
     */
    default void transferFailed(UploadFileRequest request, TransferProgress progress, Throwable error) {
    }
}
