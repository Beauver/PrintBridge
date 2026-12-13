package com.beauver.printbridge.modelfile.mesh;

import java.util.List;

/**
 * One placed object of an {@link EditorScene}: an STL, or a build item of a 3MF (an instance of
 * an object in Bambu terms).
 *
 * @param buildItem which build item of the file it is (0-based, in file order; 0 for an STL), so
 *                  edits can be written back to the right item
 * @param objectId  the 3MF object the build item places; build items with the same one are copies
 *                  that share their parts' filament slots in a project
 * @param name      the name the slicer shows; {@code null} when the file has none
 * @param plate     the plate it is on (1-based)
 * @param placement where the object sits on the bed: its parts' positions are multiplied by this
 * @param parts     the meshes of the object in its own coordinates
 */
public record SceneObject(
        int buildItem,
        int objectId,
        String name,
        int plate,
        double[] placement,
        List<ScenePart> parts) {

    public long triangleCount() {
        return parts.stream().mapToLong(ScenePart::triangleCount).sum();
    }
}
