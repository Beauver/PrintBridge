package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;

/**
 * Where OrcaSlicer and Bambu Studio put the plates of a project: side by side,
 * {@link ThreeMfMeshReader#PLATE_STRIDE} beds apart, in as many columns as the square root of the
 * plate count (rounded up), rows towards −y. OrcaSlicer decides which plate an object is on by
 * where it is, so a written project must place its objects exactly so (#109).
 */
final class PlateGrid {

    private final int columns;
    private final PreviewBed bed;

    PlateGrid(int plateCount, PreviewBed bed) {
        this.columns = (int) Math.ceil(Math.sqrt(plateCount));
        this.bed = bed;
    }

    /** Moves something on a bed to the same spot on plate {@code plateNumber} (1-based). */
    Transform toPlate(int plateNumber) {
        int position = plateNumber - 1;
        double x = (position % columns) * bed.x() * ThreeMfMeshReader.PLATE_STRIDE;
        double y = -(position / columns) * bed.y() * ThreeMfMeshReader.PLATE_STRIDE;
        return Transform.translation(x, y, 0);
    }
}
