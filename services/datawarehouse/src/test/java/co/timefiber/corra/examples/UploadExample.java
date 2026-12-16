package co.timefiber.corra.examples;

// snippet-start:dw-upload
import co.timefiber.corra.services.datawarehouse.DataWarehouseClient;
import co.timefiber.corra.services.datawarehouse.model.CompleteUploadResponse;
import co.timefiber.corra.services.datawarehouse.transfer.UploadFileRequest;
import java.nio.file.Paths;

public class UploadExample {
    public static void main(String[] args) {
        // Credentials and cell come from the default chain:
        // environment variables, then ~/.corra/credentials and ~/.corra/config.
        try (DataWarehouseClient dw = DataWarehouseClient.create()) {
            CompleteUploadResponse upload = dw.uploadFile(
                UploadFileRequest.builder().folder("loans-daily").build(),
                Paths.get("exports/loans-2026-12-16.csv"));

            System.out.printf("Uploaded %s (%d bytes): %s%n",
                upload.fileName(), upload.sizeBytes(), upload.uploadId());
        }
    }
}
// snippet-end:dw-upload
