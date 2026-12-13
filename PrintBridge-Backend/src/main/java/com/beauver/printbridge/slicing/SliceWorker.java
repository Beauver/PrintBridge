package com.beauver.printbridge.slicing;

import com.beauver.printbridge.modelfile.FilePlatesChanged;
import com.beauver.printbridge.slicing.client.GcodeSlice;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.client.SlicedGcode;
import com.beauver.printbridge.slicing.client.SlicerClient;
import com.beauver.printbridge.slicing.client.SlicerException;
import io.quarkus.logging.Log;
import io.quarkus.runtime.Startup;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs queued slicing jobs one at a time on a single background thread. The slicer call happens
 * outside any transaction, since it can take minutes.
 */
@ApplicationScoped
public class SliceWorker {

    /** Fired after a slice is saved: its colours may differ from the file's (#76). */
    @Inject
    Event<FilePlatesChanged> platesChanged;

    @Inject
    SlicingService service;

    @Inject
    SlicerClient client;

    @Inject
    PrioritySliceQueue priority;

    /** Off in tests, which call {@link #drain()} themselves. */
    @ConfigProperty(name = "printbridge.slicing.worker-autostart", defaultValue = "true")
    boolean autostart;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofVirtual().name("slice-worker").factory());
    private final AtomicBoolean scheduled = new AtomicBoolean();

    /** Called by Quarkus once the application has started: continue where the last run stopped. */
    @Startup
    void onStart() {
        service.requeueInterrupted();
        wake();
    }

    /** Makes sure the queue gets worked through; cheap to call often. */
    public void wake() {
        if (autostart && scheduled.compareAndSet(false, true)) {
            executor.submit(() -> {
                scheduled.set(false);
                drain();
            });
        }
    }

    /**
     * Runs jobs until the queue is empty (or slicing is switched off); returns how many ran.
     * Someone's waiting for a priority slice (#109), so those go first, also between files.
     */
    public int drain() {
        int count = 0;
        while (true) {
            Optional<PrioritySlice> first = priority.next();
            if (first.isPresent()) {
                run(first.get());
                count++;
                continue;
            }
            Optional<SliceJob> job = service.claimNext();
            if (job.isEmpty()) {
                return count;
            }
            run(job.get());
            count++;
        }
    }

    private void run(PrioritySlice slice) {
        try {
            if (slice.keepGcode()) {
                GcodeSlice sliced = client.sliceWithGcode(slice.file(), slice.plan(), slice.timeout());
                slice.completed(sliced.response(), sliced.gcode());
            } else {
                slice.completed(client.slice(slice.file(), slice.plan(), slice.timeout()), SlicedGcode.none());
            }
        } catch (SlicerException e) {
            slice.failed(e.getMessage());
        } catch (RuntimeException e) {
            Log.error("A priority slice failed unexpectedly", e);
            slice.failed("Unexpected error while slicing");
        }
    }

    private void run(SliceJob job) {
        try {
            if (job.keepGcode()) {
                GcodeSlice sliced = client.sliceWithGcode(job.file(), job.plan(), job.timeout());
                try {
                    service.complete(job.fileId(), job.plan(), sliced.response(), sliced.gcode());
                } finally {
                    sliced.gcode().delete();
                }
            } else {
                SliceResponse response = client.slice(job.file(), job.plan(), job.timeout());
                service.complete(job.fileId(), job.plan(), response, SlicedGcode.none());
            }
            platesChanged.fire(new FilePlatesChanged(job.fileId()));
        } catch (SlicerException e) {
            service.fail(job.fileId(), e.getMessage());
        } catch (RuntimeException e) {
            Log.errorf(e, "Slicing file %d failed unexpectedly", job.fileId());
            service.fail(job.fileId(), "Unexpected error while slicing");
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
