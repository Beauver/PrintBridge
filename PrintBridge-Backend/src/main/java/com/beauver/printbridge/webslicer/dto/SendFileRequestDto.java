package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Send a request file's edited project back to its request (#111).
 *
 * @param sliceId the editor's last slice; left out when it has none. Used only when it is finished
 *                and of exactly this layout
 */
public record SendFileRequestDto(
        @NotNull(message = "Choose whether to add or replace") SendMode mode,
        @NotNull @Valid EditorLayoutDto layout,
        @Size(max = 100) String sliceId) {
}
