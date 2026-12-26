package com.beauver.printbridge.webslicer.dto;

import java.math.BigDecimal;

/**
 * Where the editor's slice settings start (#109), like the "Re-slice with…" dialog.
 *
 * @param printerId        {@code null} when there is no printer to start from
 * @param projectSettings  the project's own process (its printer settings, on its own printer and
 *                         nozzle); {@code process} is then not used
 * @param projectFilaments the project's filaments; {@code filament} is then not used
 */
public record EditorSliceChoiceDto(
        Long printerId,
        BigDecimal nozzle,
        boolean projectSettings,
        String process,
        boolean projectFilaments,
        String filament) {
}
