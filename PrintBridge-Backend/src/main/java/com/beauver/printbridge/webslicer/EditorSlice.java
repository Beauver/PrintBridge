package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.slicing.PrioritySlice;
import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.webslicer.dto.EditorPlateDto;
import com.beauver.printbridge.webslicer.dto.EditorSlotDto;
import io.quarkus.logging.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One slice of the editor's arrangement (#109), kept in memory until someone asks for the result
 * (see {@link EditorSliceStore}). Its project file is removed once it has been sliced.
 */
public class EditorSlice implements PrioritySlice {

    private final String id = UUID.randomUUID().toString();
    private final long ownerId;
    private final Path file;
    private final SlicePlan plan;
    private final Duration timeout;
    private final List<EditorPlateDto> plates;
    private final List<EditorSlotDto> slots;
    private SliceStatus status = SliceStatus.QUEUED;
    private boolean cancelled;
    private SliceResponse response;
    private String error;
    private Instant finishedAt;

    /**
     * @param plates the editor's plates that are sliced, in the order of the project's plates
     * @param slots  the editor's filament slots, for the price (#110)
     */
    public EditorSlice(long ownerId, Path file, SlicePlan plan, Duration timeout, List<EditorPlateDto> plates,
                       List<EditorSlotDto> slots) {
        this.ownerId = ownerId;
        this.file = file;
        this.plan = plan;
        this.timeout = timeout;
        this.plates = List.copyOf(plates);
        this.slots = List.copyOf(slots);
    }

    public String id() {
        return id;
    }

    public long ownerId() {
        return ownerId;
    }

    public List<EditorPlateDto> plates() {
        return plates;
    }

    public List<EditorSlotDto> slots() {
        return slots;
    }

    public synchronized SliceStatus status() {
        return status;
    }

    public synchronized SliceResponse response() {
        return response;
    }

    public synchronized String error() {
        return error;
    }

    public synchronized Instant finishedAt() {
        return finishedAt;
    }

    @Override
    public synchronized boolean start() {
        if (cancelled) {
            return false;
        }
        status = SliceStatus.RUNNING;
        return true;
    }

    @Override
    public Path file() {
        return file;
    }

    @Override
    public SlicePlan plan() {
        return plan;
    }

    @Override
    public Duration timeout() {
        return timeout;
    }

    @Override
    public void completed(SliceResponse sliced) {
        synchronized (this) {
            status = SliceStatus.DONE;
            response = sliced;
            finishedAt = Instant.now();
        }
        deleteFile();
    }

    @Override
    public void failed(String message) {
        synchronized (this) {
            status = SliceStatus.FAILED;
            error = message;
            finishedAt = Instant.now();
        }
        deleteFile();
    }

    /** Drops the slice while it is waiting; a running one finishes. Returns whether it was dropped. */
    public boolean cancelIfWaiting() {
        synchronized (this) {
            if (status != SliceStatus.QUEUED) {
                return false;
            }
            cancelled = true;
            status = SliceStatus.FAILED;
            error = "Replaced by a newer slice";
            finishedAt = Instant.now();
        }
        deleteFile();
        return true;
    }

    private void deleteFile() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            Log.warnf(e, "Could not delete the editor slice file %s", file);
        }
    }
}
