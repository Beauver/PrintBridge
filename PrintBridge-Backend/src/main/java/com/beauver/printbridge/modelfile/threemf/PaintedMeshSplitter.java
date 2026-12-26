package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Splits a mesh by its colour painting (#121) into one mesh per filament, as Bambu Studio and
 * OrcaSlicer paint it: a triangle's {@code paint_color} attribute holds a tree that splits the
 * triangle into smaller ones, each with a state (0: unpainted, so the part's own filament; N:
 * filament N).
 *
 * <p>The code is the slicers' {@code TriangleSelector} serialisation, written as hex with the
 * last nibble first, so it is read from the end. Each nibble of a node: the low two bits are
 * the number of split sides (0: a leaf), the high two the special side of a split, or the state
 * of a leaf; a leaf with both high bits set takes the next nibble plus 3 as its state. A split
 * node is followed by its children, the last child first. A split rebuilds the sub-triangles
 * exactly as the slicer does ({@code TriangleSelector::perform_split}), so the colour edges are
 * where the slicer prints them.
 */
final class PaintedMeshSplitter {

    /** The most a leaf's state can be: an extended nibble of 15 plus 3. */
    static final int MAX_STATE = 18;

    /** One filament's share of a mesh: its own vertices (x, y, z each) and triangles. */
    record Region(boolean painted, int filament, float[] positions, int[] indices) {

        int vertexCount() {
            return positions.length / 3;
        }

        int triangleCount() {
            return indices.length / 3;
        }
    }

    /** A corner of a (sub-)triangle: a vertex of the mesh, or a point made by splitting. */
    private record Corner(int vertex, double x, double y, double z) {

        static final int MADE = -1;

        static Corner midpoint(Corner first, Corner second) {
            return new Corner(MADE, (first.x + second.x) / 2, (first.y + second.y) / 2, (first.z + second.z) / 2);
        }
    }

    private record Leaf(Corner first, Corner second, Corner third, int state) {
    }

    /** Thrown inside the decoder for a code the slicer couldn't have written. */
    private static final class InvalidCodeException extends Exception {
    }

    private PaintedMeshSplitter() {
    }

    /**
     * The regions of a placed mesh, in the mesh's own coordinates (its transform not applied): one
     * unpainted region for a mesh without painting, else see {@link #split}.
     */
    static List<Region> regionsOf(ThreeMfGeometry.PlacedMesh mesh, int filamentCount, TriangleCounter counter)
            throws ModelTooDetailedException {
        if (mesh.paintCodes().isEmpty()) {
            counter.add(mesh.triangleCount());
            return List.of(new Region(false, 0, Arrays.copyOf(mesh.vertices(), mesh.vertexCount() * 3),
                    Arrays.copyOf(mesh.triangles(), mesh.triangleCount() * 3)));
        }
        return split(mesh.vertices(), mesh.vertexCount(), mesh.triangles(), mesh.triangleCount(),
                mesh.paintCodes(), filamentCount, counter);
    }

    /**
     * The regions of a mesh: the unpainted one first, then the painted ones by filament; empty
     * regions are left out. Paint for a filament above {@code filamentCount} (or 0), or a code
     * that can't be read, counts as unpainted, as the slicer prints it in the part's filament.
     *
     * @param paintCodes the {@code paint_color} per painted triangle index
     * @param counter    charged with every triangle that comes out, sub-triangles included
     */
    static List<Region> split(float[] vertices, int vertexCount, int[] triangles, int triangleCount,
                              Map<Integer, String> paintCodes, int filamentCount, TriangleCounter counter)
            throws ModelTooDetailedException {
        Map<Integer, RegionBuilder> builders = new TreeMap<>();
        for (int triangle = 0; triangle < triangleCount; triangle++) {
            int offset = triangle * 3;
            String code = paintCodes.get(triangle);
            if (code == null) {
                counter.add(1);
                builders.computeIfAbsent(0, state -> new RegionBuilder(vertexCount))
                        .addMeshTriangle(vertices, triangles[offset], triangles[offset + 1], triangles[offset + 2]);
                continue;
            }
            Corner first = corner(vertices, triangles[offset]);
            Corner second = corner(vertices, triangles[offset + 1]);
            Corner third = corner(vertices, triangles[offset + 2]);
            List<Leaf> leaves;
            try {
                leaves = decode(code, first, second, third);
            } catch (InvalidCodeException e) {
                leaves = List.of(new Leaf(first, second, third, 0));
            }
            counter.add(leaves.size());
            for (Leaf leaf : leaves) {
                int state = leaf.state();
                if (state > filamentCount) {
                    state = 0;
                }
                builders.computeIfAbsent(state, key -> new RegionBuilder(vertexCount)).addLeaf(leaf);
            }
        }
        List<Region> regions = new ArrayList<>();
        for (Map.Entry<Integer, RegionBuilder> entry : builders.entrySet()) {
            int state = entry.getKey();
            regions.add(entry.getValue().build(state != 0, state));
        }
        return regions;
    }

    private static Corner corner(float[] vertices, int vertex) {
        int offset = vertex * 3;
        return new Corner(vertex, vertices[offset], vertices[offset + 1], vertices[offset + 2]);
    }

    /** The leaves of one triangle's tree, in the order the code lists them. */
    private static List<Leaf> decode(String code, Corner first, Corner second, Corner third)
            throws InvalidCodeException {
        Nibbles nibbles = new Nibbles(code);
        List<Leaf> leaves = new ArrayList<>();
        // Without recursion: a hostile code could nest deeper than the stack allows.
        Deque<Corner[]> pending = new ArrayDeque<>();
        pending.push(new Corner[]{first, second, third});
        while (!pending.isEmpty()) {
            Corner[] triangle = pending.pop();
            int nibble = nibbles.next();
            int splitSides = nibble & 0b11;
            int high = nibble >> 2;
            if (splitSides == 0) {
                int state = high;
                if (high == 0b11) {
                    state = nibbles.next() + 3;
                }
                leaves.add(new Leaf(triangle[0], triangle[1], triangle[2], state));
                continue;
            }
            if (high > 2) {
                throw new InvalidCodeException();
            }
            List<Corner[]> children = children(triangle, splitSides, high);
            // The code lists the last child first; the stack hands out the last one pushed.
            for (Corner[] child : children) {
                pending.push(child);
            }
        }
        return leaves;
    }

    /**
     * The sub-triangles of a split, in the slicer's child order: the corners start at the special
     * side, and new corners are the midpoints of the split edges.
     */
    private static List<Corner[]> children(Corner[] triangle, int splitSides, int specialSide) {
        Corner v0 = triangle[specialSide];
        Corner v1 = triangle[(specialSide + 1) % 3];
        Corner v2 = triangle[(specialSide + 2) % 3];
        return switch (splitSides) {
            case 1 -> {
                Corner middle12 = Corner.midpoint(v2, v1);
                yield List.of(new Corner[]{v0, v1, middle12}, new Corner[]{middle12, v2, v0});
            }
            case 2 -> {
                Corner middle01 = Corner.midpoint(v1, v0);
                Corner middle02 = Corner.midpoint(v0, v2);
                yield List.of(new Corner[]{v0, middle01, middle02}, new Corner[]{middle01, v1, middle02},
                        new Corner[]{v1, v2, middle02});
            }
            default -> {
                Corner middle01 = Corner.midpoint(v1, v0);
                Corner middle12 = Corner.midpoint(v2, v1);
                Corner middle20 = Corner.midpoint(v0, v2);
                yield List.of(new Corner[]{v0, middle01, middle20}, new Corner[]{middle01, v1, middle12},
                        new Corner[]{middle12, v2, middle20}, new Corner[]{middle01, middle12, middle20});
            }
        };
    }

    /** The hex digits of a code, from the last to the first. */
    private static final class Nibbles {
        private final String code;
        private int position;

        Nibbles(String code) {
            this.code = code;
            this.position = code.length() - 1;
        }

        int next() throws InvalidCodeException {
            if (position < 0) {
                throw new InvalidCodeException();
            }
            int value = Character.digit(code.charAt(position), 16);
            position--;
            if (value < 0) {
                throw new InvalidCodeException();
            }
            return value;
        }
    }

    /** Collects a region's triangles; the mesh's vertices it uses are copied once. */
    private static final class RegionBuilder {
        private final int[] vertexIndex;
        private float[] positions = new float[3 * 256];
        private int vertexCount;
        private int[] indices = new int[3 * 256];
        private int indexCount;

        RegionBuilder(int meshVertexCount) {
            vertexIndex = new int[meshVertexCount];
            Arrays.fill(vertexIndex, -1);
        }

        void addMeshTriangle(float[] vertices, int first, int second, int third) {
            addIndex(meshVertex(vertices, first));
            addIndex(meshVertex(vertices, second));
            addIndex(meshVertex(vertices, third));
        }

        void addLeaf(Leaf leaf) {
            addIndex(vertexOf(leaf.first()));
            addIndex(vertexOf(leaf.second()));
            addIndex(vertexOf(leaf.third()));
        }

        Region build(boolean painted, int filament) {
            return new Region(painted, filament, Arrays.copyOf(positions, vertexCount * 3),
                    Arrays.copyOf(indices, indexCount));
        }

        private int vertexOf(Corner corner) {
            if (corner.vertex() != Corner.MADE && vertexIndex[corner.vertex()] >= 0) {
                return vertexIndex[corner.vertex()];
            }
            int index = addVertex(corner.x(), corner.y(), corner.z());
            if (corner.vertex() != Corner.MADE) {
                vertexIndex[corner.vertex()] = index;
            }
            return index;
        }

        private int meshVertex(float[] vertices, int vertex) {
            if (vertexIndex[vertex] < 0) {
                int offset = vertex * 3;
                vertexIndex[vertex] = addVertex(vertices[offset], vertices[offset + 1], vertices[offset + 2]);
            }
            return vertexIndex[vertex];
        }

        private int addVertex(double x, double y, double z) {
            if (vertexCount * 3 + 3 > positions.length) {
                positions = Arrays.copyOf(positions, positions.length * 2);
            }
            int offset = vertexCount * 3;
            positions[offset] = (float) x;
            positions[offset + 1] = (float) y;
            positions[offset + 2] = (float) z;
            return vertexCount++;
        }

        private void addIndex(int index) {
            if (indexCount == indices.length) {
                indices = Arrays.copyOf(indices, indices.length * 2);
            }
            indices[indexCount++] = index;
        }
    }
}
