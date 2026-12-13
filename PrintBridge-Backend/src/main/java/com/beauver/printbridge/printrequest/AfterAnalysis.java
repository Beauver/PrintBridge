package com.beauver.printbridge.printrequest;

/**
 * What happens to a new file once its row is committed and its model analysed. Usually it is
 * queued for server slicing; the web slicer stores the slice it already made instead (#111).
 */
@FunctionalInterface
public interface AfterAnalysis {

    /** Runs outside a transaction. A failure is logged and doesn't fail the upload: the file is stored. */
    void run(long fileId);
}
