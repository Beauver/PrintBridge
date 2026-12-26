package com.beauver.printbridge.modelfile.mesh;

/**
 * A mesh of a {@link SceneObject}, in the object's own coordinates (mm).
 *
 * @param part        the part of the object it belongs to (a project's part id, else the object's
 *                    own id); an object's part may have several meshes
 * @param slot        the filament slot the part is printed with (1-based, see
 *                    {@link EditorScene#slots()}); the same for all meshes of a part
 * @param painted     the mesh is the part's colour painting with one filament (#121): it keeps
 *                    {@code paintedSlot} when the part's slot changes
 * @param paintedSlot the slot (1-based) the painting uses; only meaningful when {@code painted}
 * @param positions   x, y, z per vertex
 * @param indices     three vertex indices per triangle
 */
public record ScenePart(
        int part,
        int slot,
        boolean painted,
        int paintedSlot,
        float[] positions,
        int[] indices) {

    /** A mesh without painting: drawn in its part's slot. */
    public static ScenePart unpainted(int part, int slot, float[] positions, int[] indices) {
        return new ScenePart(part, slot, false, 0, positions, indices);
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return indices.length / 3;
    }
}
