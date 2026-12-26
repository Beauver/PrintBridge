package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Slice the editor's arrangement (#109).
 *
 * @param projectSettings  slice with the project's own process (only a project on its own printer
 *                         and nozzle); otherwise {@code process} is required
 * @param projectFilaments slice with the project's filaments (projects only); otherwise
 *                         {@code filament} is required
 * @param plates           every plate of the editor, also empty ones (they aren't sliced)
 * @param slots            the filament slots (#110); with {@code projectFilaments} as many as the
 *                         project has
 */
public record EditorSliceRequestDto(
        @NotNull Long printerId,
        @NotNull BigDecimal nozzle,
        boolean projectSettings,
        @Size(max = 200) String process,
        boolean projectFilaments,
        @Size(max = 200) String filament,
        @NotNull @Valid SliceOverridesDto overrides,
        @NotNull @Size(min = 1, max = 500) List<@NotNull @Valid EditorPlateDto> plates,
        @NotNull @Size(min = 1, max = 5000) List<@NotNull @Valid PlacedObjectDto> objects,
        @NotNull @Size(min = 1, max = 16) List<@NotNull @Valid EditorSlotDto> slots) {
}
