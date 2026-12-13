package com.beauver.printbridge.slicing;

import java.nio.file.Path;
import java.time.Duration;

/**
 * A claimed job: everything the worker needs to call the slicer outside a transaction.
 *
 * @param keepGcode whether the G-code is saved with the result (#112, Settings → Slicing)
 */
public record SliceJob(long fileId, Path file, SlicePlan plan, Duration timeout, boolean keepGcode) {
}
