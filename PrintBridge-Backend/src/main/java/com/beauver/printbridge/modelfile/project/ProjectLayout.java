package com.beauver.printbridge.modelfile.project;

import com.beauver.printbridge.modelfile.mesh.PreviewBed;

import java.util.List;
import java.util.Map;

/**
 * How the web slicer's editor arranged a model (#109), to write it as an OrcaSlicer project.
 *
 * @param bed             the bed the placements are on; plates are laid out side by side, as
 *                        OrcaSlicer does for this bed
 * @param plates          the plates in order (plate 1 first), each with at least one object
 * @param projectSettings settings to change in the project's own settings; only used for a project
 *                        that has them (keys and values as OrcaSlicer writes them)
 * @param filamentColors  "#RRGGBB" per filament slot to write into a project's own filaments (#110);
 *                        empty keeps them (the slicer then loads a filament profile per slot)
 * @param filamentSlots   how many filament slots the project gets (#110); a project with another
 *                        number of filaments gets its filament settings resized to it
 */
public record ProjectLayout(
        PreviewBed bed,
        List<LayoutPlate> plates,
        Map<String, String> projectSettings,
        List<String> filamentColors,
        int filamentSlots) {
}
