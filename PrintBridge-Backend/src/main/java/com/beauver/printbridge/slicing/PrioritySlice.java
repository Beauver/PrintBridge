package com.beauver.printbridge.slicing;

import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.client.SlicedGcode;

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

    /** Whether the slice keeps its G-code (#112). */
    boolean keepGcode();

    /** @param gcode the G-code per plate when {@link #keepGcode()}, else none; the job deletes it */
    void completed(SliceResponse response, SlicedGcode gcode);

    void failed(String message);
}
