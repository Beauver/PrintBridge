package com.beauver.printbridge.slicing.result;

import com.beauver.printbridge.modelfile.analysis.FilamentUsage;
import java.util.List;

/**
 * Server slicing result of one plate: the numbers, or OrcaSlicer's reason for refusing it.
 *
 * @param seconds    estimated print time
 * @param error      why OrcaSlicer refused the plate; {@code null} when sliced
 * @param gcodeSaved whether the plate's G-code is stored for the admin to download (#112)
 */
public record SlicedPlate(
        int index,
        Double grams,
        Long seconds,
        List<FilamentUsage> filaments,
        String error,
        boolean gcodeSaved) {

    /** A plate without saved G-code. */
    public SlicedPlate(int index, Double grams, Long seconds, List<FilamentUsage> filaments, String error) {
        this(index, grams, seconds, filaments, error, false);
    }

    public SlicedPlate withGcodeSaved() {
        return new SlicedPlate(index, grams, seconds, filaments, error, true);
    }
}
