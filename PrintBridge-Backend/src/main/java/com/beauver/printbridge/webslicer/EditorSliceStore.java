package com.beauver.printbridge.webslicer;

import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The editor slices (#109) until their results have been around for a while. In memory: the
 * editor asks again after a restart. A user has one slice at a time: a newer one replaces a
 * waiting one (a running one finishes).
 */
@ApplicationScoped
public class EditorSliceStore {

    private final Map<String, EditorSlice> slices = new ConcurrentHashMap<>();
    private final Map<Long, EditorSlice> latestByOwner = new ConcurrentHashMap<>();

    /**
     * Adds a slice and drops the owner's waiting one, if any. The G-code of the owner's previous
     * slice is deleted (#112): only the newest slice is sent with a project.
     */
    public void add(EditorSlice slice) {
        slices.put(slice.id(), slice);
        EditorSlice previous = latestByOwner.put(slice.ownerId(), slice);
        if (previous == null) {
            return;
        }
        if (previous.cancelIfWaiting()) {
            slices.remove(previous.id());
        } else {
            previous.discardGcode();
        }
    }

    public Optional<EditorSlice> findOwn(String id, long ownerId) {
        return Optional.ofNullable(slices.get(id)).filter(slice -> slice.ownerId() == ownerId);
    }

    /** Forgets the slices that finished before {@code moment}; returns how many. */
    public int removeFinishedBefore(Instant moment) {
        int removed = 0;
        for (EditorSlice slice : slices.values()) {
            Instant finishedAt = slice.finishedAt();
            if (finishedAt != null && finishedAt.isBefore(moment)) {
                slices.remove(slice.id());
                latestByOwner.remove(slice.ownerId(), slice);
                slice.discardGcode();
                removed++;
            }
        }
        return removed;
    }
}
