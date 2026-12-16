package co.timefiber.corra.services.datawarehouse.transfer;

/** A snapshot of an upload's progress. */
public final class TransferProgress {
    private final long totalBytes;
    private final long transferredBytes;
    private final int partsTotal;
    private final int partsCompleted;

    TransferProgress(long totalBytes, long transferredBytes, int partsTotal, int partsCompleted) {
        this.totalBytes = totalBytes;
        this.transferredBytes = transferredBytes;
        this.partsTotal = partsTotal;
        this.partsCompleted = partsCompleted;
    }

    /** @return the file's size */
    public long totalBytes() { return totalBytes; }
    /** @return bytes in parts Corra has confirmed */
    public long transferredBytes() { return transferredBytes; }
    /** @return the number of parts (0 until the upload is created) */
    public int partsTotal() { return partsTotal; }
    /** @return the parts Corra has confirmed */
    public int partsCompleted() { return partsCompleted; }
    /** @return transferred / total, from 0.0 to 1.0 */
    public double ratioTransferred() { return totalBytes == 0 ? 0.0 : (double) transferredBytes / totalBytes; }

    @Override
    public String toString() {
        return String.format("%d/%d bytes (%.1f%%), %d/%d parts", transferredBytes, totalBytes, ratioTransferred() * 100,
                partsCompleted, partsTotal);
    }
}
