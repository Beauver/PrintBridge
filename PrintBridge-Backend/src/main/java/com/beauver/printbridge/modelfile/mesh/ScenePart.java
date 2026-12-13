package com.beauver.printbridge.modelfile.mesh;

/**
 * A mesh of a {@link SceneObject}, in the object's own coordinates (mm).
 *
 * @param part      the part of the object it belongs to (a project's part id, else the object's own
 *                  id); an object's part may have several meshes
 * @param slot      the filament slot it is printed with (1-based, see {@link EditorScene#slots()})
 * @param positions x, y, z per vertex
 * @param indices   three vertex indices per triangle
 */
public record ScenePart(int part, int slot, float[] positions, int[] indices) {

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return indices.length / 3;
    }
}
