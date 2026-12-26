package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The editor's arrangement without slice settings (#111): its plates, objects and filament slots,
 * with the same rules as in {@link EditorSliceRequestDto}.
 */
public record EditorLayoutDto(
        @NotNull @Size(min = 1, max = 500) List<@NotNull @Valid EditorPlateDto> plates,
        @NotNull @Size(min = 1, max = 5000) List<@NotNull @Valid PlacedObjectDto> objects,
        @NotNull @Size(min = 1, max = 16) List<@NotNull @Valid EditorSlotDto> slots) {
}
