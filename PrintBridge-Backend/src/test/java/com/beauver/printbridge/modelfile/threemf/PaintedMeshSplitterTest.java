package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.threemf.PaintedMeshSplitter.Region;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PaintedMeshSplitterTest {

    /** One triangle: (0,0), (4,0), (0,4) on z = 0. */
    static final float[] TRIANGLE = {0, 0, 0, 4, 0, 0, 0, 4, 0};
    static final int[] ONE = {0, 1, 2};
    /** Two triangles sharing the edge from (4,0) to (0,4). */
    static final float[] SQUARE = {0, 0, 0, 4, 0, 0, 0, 4, 0, 4, 4, 0};
    static final int[] TWO = {0, 1, 2, 1, 3, 2};

    private static List<Region> split(float[] vertices, int[] triangles, Map<Integer, String> paintCodes,
                                      int filamentCount) throws ModelTooDetailedException {
        return PaintedMeshSplitter.split(vertices, vertices.length / 3, triangles, triangles.length / 3, paintCodes,
                filamentCount, new TriangleCounter(1000));
    }

    /** The region's triangles as "x,y x,y x,y" (z is always 0 here), in order. */
    private static List<String> triangles(Region region) {
        List<String> result = new ArrayList<>();
        float[] positions = region.positions();
        int[] indices = region.indices();
        for (int i = 0; i + 2 < indices.length; i += 3) {
            List<String> corners = new ArrayList<>();
            for (int corner = 0; corner < 3; corner++) {
                int offset = indices[i + corner] * 3;
                corners.add(format(positions[offset]) + "," + format(positions[offset + 1]));
            }
            result.add(String.join(" ", corners));
        }
        return result;
    }

    private static String format(float value) {
        if (value == Math.rint(value)) {
            return String.valueOf((int) value);
        }
        return String.valueOf(value);
    }

    @Test
    void meshWithoutPaintingIsOneUnpaintedRegionSharingVertices() throws Exception {
        List<Region> regions = split(SQUARE, TWO, Map.of(), 4);

        assertEquals(1, regions.size());
        Region region = regions.getFirst();
        assertFalse(region.painted());
        assertEquals(4, region.vertexCount());
        assertEquals(List.of("0,0 4,0 0,4", "4,0 4,4 0,4"), triangles(region));
    }

    @Test
    void wholeTrianglesTakeTheirState() throws Exception {
        // "4": state 1; "8": state 2; "0C": extended, 0 + 3; "1C": 1 + 3.
        for (Map.Entry<String, Integer> code : Map.of("4", 1, "8", 2, "0C", 3, "1C", 4).entrySet()) {
            List<Region> regions = split(TRIANGLE, ONE, Map.of(0, code.getKey()), 4);

            assertEquals(1, regions.size(), code.getKey());
            assertTrue(regions.getFirst().painted());
            assertEquals(code.getValue(), regions.getFirst().filament(), code.getKey());
            assertEquals(List.of("0,0 4,0 0,4"), triangles(regions.getFirst()));
        }
    }

    @Test
    void regionsAreUnpaintedFirstThenByFilament() throws Exception {
        List<Region> regions = split(SQUARE, TWO, Map.of(1, "8"), 4);

        assertEquals(2, regions.size());
        assertFalse(regions.get(0).painted());
        assertEquals(List.of("0,0 4,0 0,4"), triangles(regions.get(0)));
        assertTrue(regions.get(1).painted());
        assertEquals(2, regions.get(1).filament());
        assertEquals(List.of("4,0 4,4 0,4"), triangles(regions.get(1)));
    }

    @Test
    void stateZeroIsUnpainted() throws Exception {
        List<Region> regions = split(TRIANGLE, ONE, Map.of(0, "0"), 4);

        assertEquals(1, regions.size());
        assertFalse(regions.getFirst().painted());
    }

    @Test
    void splitsOneSideLikeTheSlicer() throws Exception {
        // Root 0x1: one split side, special side 0, so the edge (4,0)-(0,4) is halved at (2,2).
        // Children last first: child 1 state 2 (0x8), child 0 state 1 (0x4). Read from the end.
        List<Region> regions = split(TRIANGLE, ONE, Map.of(0, "481"), 4);

        assertEquals(2, regions.size());
        assertEquals(1, regions.get(0).filament());
        assertEquals(List.of("0,0 4,0 2,2"), triangles(regions.get(0)));
        assertEquals(2, regions.get(1).filament());
        assertEquals(List.of("2,2 0,4 0,0"), triangles(regions.get(1)));
    }

    @Test
    void splitsTwoSidesStartingAtTheSpecialSide() throws Exception {
        // Root 0x6: two split sides, special side 1, so the corners start at (4,0): v0 (4,0),
        // v1 (0,4), v2 (0,0). Children last first: 0x0 (unpainted), 0x4 (state 1), 0x8 (state 2).
        List<Region> regions = split(TRIANGLE, ONE, Map.of(0, "8406"), 4);

        assertEquals(List.of(false, true, true), regions.stream().map(Region::painted).toList());
        assertEquals(List.of("0,4 0,0 2,0"), triangles(regions.get(0)));
        assertEquals(List.of("2,2 0,4 2,0"), triangles(regions.get(1)));
        assertEquals(List.of("4,0 2,2 2,0"), triangles(regions.get(2)));
    }

    @Test
    void splitsThreeSidesIntoFour() throws Exception {
        // Root 0x3; children last first: 0xC 0x0 (state 3), 0x4 (1), 0x8 (2), 0x0 (unpainted).
        List<Region> regions = split(TRIANGLE, ONE, Map.of(0, "0840C3"), 4);

        assertEquals(List.of(0, 1, 2, 3), regions.stream().map(Region::filament).toList());
        assertEquals(List.of("0,0 2,0 0,2"), triangles(regions.get(0)));
        assertEquals(List.of("2,2 0,4 0,2"), triangles(regions.get(1)));
        assertEquals(List.of("2,0 4,0 2,2"), triangles(regions.get(2)));
        assertEquals(List.of("2,0 2,2 0,2"), triangles(regions.get(3)));
    }

    @Test
    void splitsNestedTrees() throws Exception {
        // Root 0x1 halves the triangle; its last child (2,2) (0,4) (0,0) is split again (0x1, two
        // children of state 1), its first child is state 2.
        List<Region> regions = split(TRIANGLE, ONE, Map.of(0, "84411"), 4);

        assertEquals(1, regions.get(0).filament());
        // (2,2) (0,4) (0,0) halved on the edge (0,4)-(0,0) at (0,2); its last child comes first.
        assertEquals(List.of("0,2 0,0 2,2", "2,2 0,4 0,2"), triangles(regions.get(0)));
        assertEquals(2, regions.get(1).filament());
        assertEquals(List.of("0,0 4,0 2,2"), triangles(regions.get(1)));
    }

    @Test
    void paintForAMissingFilamentIsUnpainted() throws Exception {
        List<Region> regions = split(SQUARE, TWO, Map.of(0, "1C", 1, "4"), 3);

        assertEquals(2, regions.size());
        assertFalse(regions.get(0).painted());
        assertEquals(List.of("0,0 4,0 0,4"), triangles(regions.get(0)));
        assertEquals(1, regions.get(1).filament());
    }

    @Test
    void unreadableCodesAreUnpainted() throws Exception {
        // Not hex; a split without children; an extended state without its nibble; a split with
        // special side 3, which the slicer never writes.
        for (String code : List.of("G", "1", "C", "4D")) {
            List<Region> regions = split(TRIANGLE, ONE, Map.of(0, code), 4);

            assertEquals(1, regions.size(), code);
            assertFalse(regions.getFirst().painted(), code);
            assertEquals(List.of("0,0 4,0 0,4"), triangles(regions.getFirst()), code);
        }
    }

    @Test
    void countsEverySubTriangle() {
        TriangleCounter counter = new TriangleCounter(3);

        ModelTooDetailedException e = assertThrows(ModelTooDetailedException.class,
                () -> PaintedMeshSplitter.split(TRIANGLE, 3, ONE, 1, Map.of(0, "0840C3"), 4, counter));
        assertEquals("The model has more than 3 triangles", e.getMessage());
    }

    @Test
    void regionsOfAnUnpaintedMeshCopyItAndCountIt() throws Exception {
        TriangleCounter counter = new TriangleCounter(2);
        ThreeMfGeometry.PlacedMesh mesh = new ThreeMfGeometry.PlacedMesh(7, SQUARE, 4, TWO, 2, Map.of(),
                Transform.identity());

        List<Region> regions = PaintedMeshSplitter.regionsOf(mesh, 4, counter);

        assertEquals(1, regions.size());
        assertNotSame(SQUARE, regions.getFirst().positions());
        assertArrayEquals(SQUARE, regions.getFirst().positions());
        assertArrayEquals(TWO, regions.getFirst().indices());
        assertThrows(ModelTooDetailedException.class, () -> counter.add(1));
    }

    @Test
    void regionsOfAPaintedMeshAreSplit() throws Exception {
        ThreeMfGeometry.PlacedMesh mesh = new ThreeMfGeometry.PlacedMesh(7, SQUARE, 4, TWO, 2, Map.of(1, "8"),
                Transform.identity());

        List<Region> regions = PaintedMeshSplitter.regionsOf(mesh, 4, new TriangleCounter(10));

        assertEquals(List.of(0, 2), regions.stream().map(Region::filament).toList());
    }
}
