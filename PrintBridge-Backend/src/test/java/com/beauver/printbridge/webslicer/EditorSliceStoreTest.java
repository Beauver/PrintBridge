package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.result.SliceStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** One editor slice per user (#109): a newer one replaces a waiting one, not a running one. */
class EditorSliceStoreTest {

    @TempDir
    Path dir;

    final EditorSliceStore store = new EditorSliceStore();

    private EditorSlice slice(long owner) throws Exception {
        Path file = Files.createTempFile(dir, "slice", ".3mf");
        SlicePlan plan = new SlicePlan("3mf", List.of(1), "P1S", null, false, null, null, 1, Map.of(), false,
                null, null);
        return new EditorSlice(owner, null, null, file, plan, Duration.ofMinutes(1), List.of());
    }

    @Test
    void replacesTheWaitingSliceAndDeletesItsFile() throws Exception {
        EditorSlice first = slice(1);
        EditorSlice second = slice(1);
        store.add(first);

        store.add(second);

        assertTrue(store.findOwn(first.id(), 1).isEmpty());
        assertEquals(SliceStatus.FAILED, first.status());
        assertFalse(first.start(), "the worker skips it");
        assertFalse(Files.exists(first.file()));
        assertTrue(store.findOwn(second.id(), 1).isPresent());
        assertTrue(store.findOwn(second.id(), 2).isEmpty());
    }

    @Test
    void aRunningSliceFinishes() throws Exception {
        EditorSlice running = slice(1);
        store.add(running);
        assertTrue(running.start());

        store.add(slice(1));

        assertEquals(SliceStatus.RUNNING, running.status());
        assertTrue(store.findOwn(running.id(), 1).isPresent());
        running.failed("Slicing timed out");
        assertEquals("Slicing timed out", running.error());
        assertFalse(Files.exists(running.file()));
        assertEquals(1, store.removeFinishedBefore(Instant.now().plusSeconds(1)));
    }
}
