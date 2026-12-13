package com.beauver.printbridge.webslicer.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the editor's slice settings offer for a model (#109). The process and filament lists come
 * from {@code GET /slicer/profiles} per printer and nozzle.
 *
 * @param printers         owned printers that are set up for slicing
 * @param project          a Bambu Studio / OrcaSlicer project with saved settings: offers the
 *                         project's filaments, and on its own printer and nozzle its own process
 * @param projectPrinter   the printer the project was made for; {@code null} for other files
 * @param projectNozzle    the nozzle the project was made for; {@code null} for other files
 * @param start            the values the settings start with
 * @param projectOverrides the designer's infill, walls and supports; {@code null} for other files
 */
public record EditorSliceOptionsDto(
        List<EditorPrinterDto> printers,
        boolean project,
        String projectPrinter,
        BigDecimal projectNozzle,
        EditorSliceChoiceDto start,
        SliceOverridesDto projectOverrides) {
}
