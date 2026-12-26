package com.beauver.printbridge.modelfile.mesh;

import java.util.List;

/**
 * What the web slicer's editor (#108) edits: the plates of a model file and its objects, each with
 * its own meshes and placement, so the browser can move them one by one.
 *
 * @param bed     the bed the objects are placed on; {@code null} when unknown (then centred on 0, 0)
 * @param plates  every plate, also the empty ones
 * @param slots   the file's filament slots, at least one (#110)
 * @param objects the placed objects, in the order of the file's build items
 */
public record EditorScene(
        PreviewBed bed,
        List<PreviewPlate> plates,
        List<SceneSlot> slots,
        List<SceneObject> objects) {

    public long triangleCount() {
        return objects.stream().mapToLong(SceneObject::triangleCount).sum();
    }
}
