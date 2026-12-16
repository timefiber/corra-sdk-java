package co.timefiber.corra.services.datawarehouse;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.services.datawarehouse.model.CompleteUploadResponse;
import co.timefiber.corra.services.datawarehouse.transfer.FileDropTransferManager;
import co.timefiber.corra.services.datawarehouse.transfer.UploadFileRequest;
import java.nio.file.Path;

/**
 * Hand-written conveniences of {@link DataWarehouseClient}. For progress, parallelism and resuming,
 * use {@link FileDropTransferManager} directly.
 */
public interface DataWarehouseClientExtensions {
    /**
     * Uploads a CSV file into a drop folder and waits until it is in the folder (8 MiB parts, 4 at a
     * time, SHA-256 per part). Then {@code waiter().waitUntilUploadLoaded(...)} waits for the pipeline.
     *
     * @param request the folder, and optionally the name, checkpoint file and listeners
     * @param source the local file
     * @return Corra's answer to CompleteUpload
     */
    default CompleteUploadResponse uploadFile(UploadFileRequest request, Path source) {
        return uploadFile(request.toBuilder().source(source).build());
    }

    /**
     * Uploads {@code request.source()} into {@code request.folder()} and waits until it is in the folder.
     *
     * @param request what to upload and where
     * @return Corra's answer to CompleteUpload
     */
    default CompleteUploadResponse uploadFile(UploadFileRequest request) {
        if (!(this instanceof DataWarehouseClient)) {
            throw new CorraClientException("uploadFile needs a DataWarehouseClient");
        }
        try (FileDropTransferManager tm = FileDropTransferManager.create((DataWarehouseClient) this)) {
            return tm.uploadFile(request);
        }
    }
}
