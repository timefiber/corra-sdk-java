/**
 * High-level file transfers into Corra Data Warehouse secure file drops:
 * {@link co.timefiber.corra.services.datawarehouse.transfer.FileDropTransferManager} splits a file
 * into 8 MiB parts, uploads them in parallel with a SHA-256 per part, reports progress, and can
 * resume an interrupted upload.
 */
package co.timefiber.corra.services.datawarehouse.transfer;
