package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Send a draft's edited project to PrintBridge as a new request (#111); name, description and
 * quantity follow the rules of a new request.
 *
 * @param sliceId the editor's last slice; left out when it has none. Used only when it is finished
 *                and of exactly this layout
 */
public record SendDraftRequestDto(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name must be at most 100 characters")
        String name,
        @Size(max = 2000, message = "Description must be at most 2000 characters")
        String description,
        @Min(value = 1, message = "Quantity must be at least 1")
        @Max(value = 100, message = "Quantity must be at most 100")
        int quantity,
        @NotNull @Valid EditorLayoutDto layout,
        @Size(max = 100) String sliceId) {
}
