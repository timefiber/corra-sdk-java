package co.timefiber.corra.services.datawarehouse.transfer;

import co.timefiber.corra.services.datawarehouse.model.CompleteUploadResponse;

/** A finished upload: the file is in the drop folder and the pipeline will load it. */
public final class CompletedFileUpload {
    private final CompleteUploadResponse response;

    CompletedFileUpload(CompleteUploadResponse response) {
        this.response = response;
    }

    /** @return Corra's answer to CompleteUpload (status {@code uploaded}, the name the file is kept under, its checksum) */
    public CompleteUploadResponse response() {
        return response;
    }

    /** @return the upload's id, for {@code getUpload} and {@code waiter().waitUntilUploadLoaded} */
    public String uploadId() {
        return response.uploadId();
    }
}
