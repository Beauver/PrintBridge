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
 */
public record ProjectLayout(PreviewBed bed, List<LayoutPlate> plates, Map<String, String> projectSettings) {
}
