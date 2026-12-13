package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.slicing.PrioritySlice;
import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.client.SlicedGcode;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.webslicer.dto.EditorPlateDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceRequestDto;
import com.beauver.printbridge.webslicer.dto.EditorSlotDto;
import io.quarkus.logging.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One slice of the editor's arrangement (#109), kept in memory until someone asks for the result
 * (see {@link EditorSliceStore}). Its project file is removed once it has been sliced; its G-code
 * (#112, previewed in the editor #113) when the store forgets it or a newer slice of the owner
 * comes in.
 */
public class EditorSlice implements PrioritySlice {

    private final String id = UUID.randomUUID().toString();
    private final long ownerId;
    private final EditorSource source;
    private final EditorSliceRequestDto request;
    private final Path file;
    private final SlicePlan plan;
    private final Duration timeout;
    private final List<EditorPlateDto> plates;
    private final boolean keepGcode;
    private SliceStatus status = SliceStatus.QUEUED;
    private boolean cancelled;
    private SliceResponse response;
    private String error;
    private Instant finishedAt;
    private SlicedGcode gcode = SlicedGcode.none();

    /**
     * @param source  the file that was edited, so the slice is only sent with that file (#111)
     * @param request what was sliced: the settings, the layout and the filament slots (#110, #111)
     * @param plates    the editor's plates that are sliced, in the order of the project's plates
     * @param keepGcode whether the G-code is kept, for the preview (#113) and so sending can save it (#112)
     */
    public EditorSlice(long ownerId, EditorSource source, EditorSliceRequestDto request, Path file, SlicePlan plan,
                       Duration timeout, List<EditorPlateDto> plates, boolean keepGcode) {
        this.ownerId = ownerId;
        this.source = source;
        this.request = request;
        this.file = file;
        this.plan = plan;
        this.timeout = timeout;
        this.plates = List.copyOf(plates);
        this.keepGcode = keepGcode;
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
        return request.slots();
    }

    public EditorSource source() {
        return source;
    }

    public EditorSliceRequestDto request() {
        return request;
    }

    public synchronized SliceStatus status() {
        return status;
    }

    public synchronized SliceResponse response() {
        return response;
    }

    /** The G-code per plate while it is kept (#112); none when it wasn't kept or was discarded. */
    public synchronized SlicedGcode gcode() {
        return gcode;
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
    public boolean keepGcode() {
        return keepGcode;
    }

    @Override
    public void completed(SliceResponse sliced, SlicedGcode slicedGcode) {
        synchronized (this) {
            status = SliceStatus.DONE;
            response = sliced;
            gcode = slicedGcode;
            finishedAt = Instant.now();
        }
        deleteFile();
    }

    /**
     * The G-code of one of the editor's plates (#113): the slice's plates are the editor's plates
     * in project order, numbered from 1 in the sliced project. Empty when the plate wasn't sliced,
     * OrcaSlicer refused it or the G-code is gone.
     */
    public Optional<Path> gcodeOfPlate(int editorPlate) {
        int position = -1;
        for (int index = 0; index < plates.size(); index++) {
            if (plates.get(index).index() == editorPlate) {
                position = index;
            }
        }
        if (position < 0) {
            return Optional.empty();
        }
        return Optional.ofNullable(gcode().plates().get(position + 1));
    }

    /** Deletes the kept G-code; the numbers stay. */
    public void discardGcode() {
        SlicedGcode discarded;
        synchronized (this) {
            discarded = gcode;
            gcode = SlicedGcode.none();
        }
        discarded.delete();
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
