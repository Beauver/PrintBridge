package com.beauver.printbridge.modelfile.mesh;

/**
 * A mesh of a {@link SceneObject}, in the object's own coordinates (mm).
 *
 * @param color     "#RRGGBB" filament colour; {@code null} for the viewer's neutral colour
 * @param positions x, y, z per vertex
 * @param indices   three vertex indices per triangle
 */
public record ScenePart(String color, float[] positions, int[] indices) {

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return indices.length / 3;
    }
}
