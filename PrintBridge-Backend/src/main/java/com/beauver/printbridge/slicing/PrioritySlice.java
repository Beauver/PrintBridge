package com.beauver.printbridge.slicing;

import com.beauver.printbridge.slicing.client.SliceResponse;

import java.nio.file.Path;
import java.time.Duration;

/**
 * A slice someone is waiting for (the web slicer's editor, #109): the {@link SliceWorker} runs it
 * before the queued files. It isn't stored; what happens with the result is up to the job.
 */
public interface PrioritySlice {

    /** Called when the worker takes the job; {@code false} when it was cancelled in the meantime. */
    boolean start();

    Path file();

    SlicePlan plan();

    Duration timeout();

    void completed(SliceResponse response);

    void failed(String message);
}
