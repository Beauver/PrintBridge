package com.beauver.printbridge.webslicer;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Instant;

/**
 * Once an hour: removes the drafts of the Slicer page (#108) that weren't sent within their
 * lifetime, and editor slice results (#109) nobody looked at for a while.
 */
@ApplicationScoped
public class DraftCleanup {

    @Inject
    WebSlicerService service;

    @Inject
    EditorSliceService slices;

    @Scheduled(every = "1h", delayed = "1m", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void deleteExpired() {
        int deleted = service.deleteExpiredDrafts(Instant.now());
        if (deleted > 0) {
            Log.infof("Deleted %d expired slicer drafts", deleted);
        }
        slices.deleteOldSlices(Instant.now());
    }
}
