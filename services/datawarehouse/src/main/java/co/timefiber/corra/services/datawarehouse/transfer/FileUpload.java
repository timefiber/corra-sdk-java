package co.timefiber.corra.services.datawarehouse.transfer;

import java.util.concurrent.CompletableFuture;

/** An upload in progress. */
public interface FileUpload {
    /** @return completes when the file is in the drop folder, or exceptionally when the upload failed or was paused */
    CompletableFuture<CompletedFileUpload> completionFuture();

    /** @return the progress now */
    TransferProgress progress();

    /**
     * Stops sending parts (parts already in flight finish) and returns the state to resume from.
     * The completion future then completes with a {@link java.util.concurrent.CancellationException}.
     *
     * @return the state, or null if the upload was not created yet
     */
    ResumableFileUpload pause();
}
