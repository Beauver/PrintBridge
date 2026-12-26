package com.beauver.printbridge.webslicer.dto;

import java.time.Instant;

/**
 * A file opened on the Slicer page (#108).
 *
 * @param expiresAt when the draft is deleted if it isn't sent before
 */
public record SlicerDraftDto(
        long id,
        String filename,
        long sizeBytes,
        Instant createdAt,
        Instant expiresAt) {
}
