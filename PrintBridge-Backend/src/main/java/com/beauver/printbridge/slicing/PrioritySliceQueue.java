package com.beauver.printbridge.slicing;

import com.beauver.printbridge.settings.SettingsService.SlicingToggled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Slices that go before the queued files (#109). Kept in memory: someone is waiting for them, so
 * after a restart they would ask again anyway.
 */
@ApplicationScoped
public class PrioritySliceQueue {

    static final String SLICING_OFF = "Server slicing was switched off";

    @Inject
    SliceWorker worker;

    private final Queue<PrioritySlice> queue = new ConcurrentLinkedQueue<>();

    public void add(PrioritySlice slice) {
        queue.add(slice);
        worker.wake();
    }

    /** The next job that wasn't cancelled, already started. */
    Optional<PrioritySlice> next() {
        PrioritySlice slice = queue.poll();
        while (slice != null) {
            if (slice.start()) {
                return Optional.of(slice);
            }
            slice = queue.poll();
        }
        return Optional.empty();
    }

    /** Switching slicing off fails the waiting jobs (a running one finishes). */
    void onToggle(@Observes SlicingToggled toggled) {
        if (toggled.enabled()) {
            return;
        }
        PrioritySlice slice = queue.poll();
        while (slice != null) {
            if (slice.start()) {
                slice.failed(SLICING_OFF);
            }
            slice = queue.poll();
        }
    }
}
