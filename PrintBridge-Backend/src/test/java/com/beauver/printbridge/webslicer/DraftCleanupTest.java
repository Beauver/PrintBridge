package com.beauver.printbridge.webslicer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DraftCleanupTest {

    @Mock
    WebSlicerService service;

    @Mock
    EditorSliceService slices;

    @InjectMocks
    DraftCleanup cleanup;

    @Test
    void deletesTheExpiredDraftsAndOldSlicesNow() {
        when(service.deleteExpiredDrafts(any(Instant.class))).thenReturn(2).thenReturn(0);
        Instant before = Instant.now();

        cleanup.deleteExpired();
        cleanup.deleteExpired();

        verify(service, times(2)).deleteExpiredDrafts(argThat(now -> !now.isBefore(before)));
        verify(slices, times(2)).deleteOldSlices(argThat(now -> !now.isBefore(before)));
    }
}
