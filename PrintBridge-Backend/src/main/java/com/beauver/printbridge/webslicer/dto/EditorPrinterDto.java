package com.beauver.printbridge.webslicer.dto;

import com.beauver.printbridge.modelfile.mesh.PreviewBed;

import java.math.BigDecimal;
import java.util.List;

/**
 * An owned printer the editor can slice on (#109), with its bed, which the editor shows when the
 * printer is chosen.
 *
 * @param process  its process profile for the default nozzle
 * @param filament its filament profile
 */
public record EditorPrinterDto(
        long id,
        String model,
        List<BigDecimal> ownedNozzles,
        BigDecimal defaultNozzle,
        String process,
        String filament,
        PreviewBed bed) {
}
