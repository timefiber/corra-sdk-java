package co.timefiber.corra.services.datawarehouse.transfer;

import co.timefiber.corra.core.internal.CorraLog;

/** Logs progress at INFO under {@code co.timefiber.corra.transfer}, at most once per 10 percent. */
public final class LoggingTransferListener implements TransferListener {
    private static final CorraLog LOG = CorraLog.get("co.timefiber.corra.transfer");
    private int lastDecile = -1;

    private LoggingTransferListener() {
    }

    /** @return a new listener (one per upload) */
    public static LoggingTransferListener create() {
        return new LoggingTransferListener();
    }

    @Override
    public void transferInitiated(UploadFileRequest request, TransferProgress progress) {
        LOG.info("Uploading {} to folder {}: {}", request.source(), request.folder(), progress);
    }

    @Override
    public synchronized void bytesTransferred(UploadFileRequest request, TransferProgress progress) {
        int decile = (int) (progress.ratioTransferred() * 10);
        if (decile > lastDecile) {
            lastDecile = decile;
            LOG.info("{}: {}", request.source(), progress);
        }
    }

    @Override
    public void transferComplete(UploadFileRequest request, TransferProgress progress) {
        LOG.info("Uploaded {} to folder {}", request.source(), request.folder());
    }

    @Override
    public void transferFailed(UploadFileRequest request, TransferProgress progress, Throwable error) {
        LOG.warn("Upload of {} failed at {}: {}", request.source(), progress, error.toString());
    }
}
