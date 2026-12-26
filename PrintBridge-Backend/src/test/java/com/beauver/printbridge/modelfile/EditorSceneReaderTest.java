package com.beauver.printbridge.modelfile;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.modelfile.mesh.SceneSlot;
import com.beauver.printbridge.modelfile.mesh.ScenePart;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.ThreeMfFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static com.beauver.printbridge.support.ThreeMfFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** The editor scene of the web slicer (#108): objects with their own meshes and placement. */
class EditorSceneReaderTest {

    @TempDir
    Path dir;

    final EditorSceneReader reader = new EditorSceneReader();
    static final PreviewBed P1S = new PreviewBed(256, 256, 250);
    static final long LIMIT = 1000;

    private EditorScene read(String name, byte[] content, PreviewBed bed) throws ModelAnalysisException {
        ModelFileType type = name.endsWith(".stl") ? ModelFileType.STL : ModelFileType.THREE_MF;
        return reader.read(ModelFiles.write(dir, name, content), type, bed, LIMIT);
    }

    /** min x, min y, min z, max x, max y, max z of the parts in the object's own coordinates. */
    private static double[] localBounds(SceneObject object) {
        double[] bounds = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE,
                -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (ScenePart part : object.parts()) {
            float[] positions = part.positions();
            for (int i = 0; i + 2 < positions.length; i += 3) {
                for (int axis = 0; axis < 3; axis++) {
                    bounds[axis] = Math.min(bounds[axis], positions[i + axis]);
                    bounds[axis + 3] = Math.max(bounds[axis + 3], positions[i + axis]);
                }
            }
        }
        return bounds;
    }

    /** The translation of a placement (its last three numbers). */
    private static double[] translation(SceneObject object) {
        double[] placement = object.placement();
        return new double[]{placement[9], placement[10], placement[11]};
    }

    @Test
    void stlIsOneObjectCentredOnTheBed() throws Exception {
        EditorScene scene = read("cube.stl", ModelFiles.cubeStl(10), P1S);

        assertEquals(P1S, scene.bed());
        assertEquals(List.of(new PreviewPlate(1, null)), scene.plates());
        SceneObject object = scene.objects().getFirst();
        assertEquals(0, object.buildItem());
        assertEquals(1, object.plate());
        assertNull(object.name());
        assertEquals(12, scene.triangleCount());
        assertEquals(List.of(SceneSlot.UNKNOWN), scene.slots());
        assertEquals(1, object.objectId());
        assertEquals(1, object.parts().getFirst().part());
        assertEquals(1, object.parts().getFirst().slot());
        // The cube keeps its own coordinates; the placement moves it to the middle of the bed.
        double[] local = localBounds(object);
        assertArrayEquals(new double[]{123 - local[0], 123 - local[1], -local[2]}, translation(object), 0.001);
    }

    @Test
    void stlWithoutBedIsCentredOnTheOrigin() throws Exception {
        EditorScene scene = read("cube.stl", ModelFiles.cubeStl(10), null);

        SceneObject object = scene.objects().getFirst();
        double[] local = localBounds(object);
        assertArrayEquals(new double[]{-5 - local[0], -5 - local[1], -local[2]}, translation(object), 0.001);
    }

    @Test
    void plainThreeMfHasAnObjectPerBuildItemCentredTogether() throws Exception {
        byte[] file = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(1, 10),
                        item(1, move(100, 100, 5)) + item(1, move(120, 100, 5))))
                .build();

        EditorScene scene = read("plain.3mf", file, P1S);

        assertEquals(2, scene.objects().size());
        assertEquals(List.of(0, 1), scene.objects().stream().map(SceneObject::buildItem).toList());
        assertArrayEquals(new double[]{0, 0, 0, 10, 10, 10}, localBounds(scene.objects().getFirst()), 0.001);
        // Together 30 mm wide: from 113 to 143 around 128, standing on the bed.
        assertArrayEquals(new double[]{113, 123, 0}, translation(scene.objects().get(0)), 0.001);
        assertArrayEquals(new double[]{133, 123, 0}, translation(scene.objects().get(1)), 0.001);
    }

    @Test
    void bambuObjectsStayOnTheirPlatesWithNamesAndColours() throws Exception {
        EditorScene scene = read("project.3mf", ThreeMfFiles.bambuProject().build(), null);

        assertEquals(List.of(new PreviewPlate(1, "First"), new PreviewPlate(2, null), new PreviewPlate(3, null)),
                scene.plates());
        assertEquals(3, scene.objects().size());
        SceneObject first = scene.objects().get(0);
        SceneObject second = scene.objects().get(1);
        SceneObject third = scene.objects().get(2);
        assertEquals(List.of(1, 1, 2), scene.objects().stream().map(SceneObject::plate).toList());
        assertEquals(List.of(0, 1, 2), scene.objects().stream().map(SceneObject::buildItem).toList());
        assertEquals("Body", first.name());
        assertNull(third.name());
        // Without the modifier (the 50 mm box): only the 10 mm cube.
        assertEquals(1, first.parts().size());
        assertArrayEquals(new double[]{0, 0, 0, 10, 10, 10}, localBounds(first), 0.001);
        assertEquals("#FFFFFF", colorOf(scene, first));
        assertArrayEquals(new double[]{0, 0, 0}, translation(first), 0.001);
        assertArrayEquals(new double[]{30, 0, 0}, translation(second), 0.001);
        // Plate 2 sits one stride (256 × 1.2) to the right in the project.
        assertEquals("#FF0000", colorOf(scene, third));
        assertArrayEquals(new double[]{-7.2, 0, 0}, translation(third), 0.001);
    }

    @Test
    void projectBedIsCentredOnTheTargetBed() throws Exception {
        EditorScene scene = read("project.3mf", ThreeMfFiles.bambuProject().build(), new PreviewBed(180, 180, 180));

        // (180 - 256) / 2 = -38 on both axes.
        assertArrayEquals(new double[]{-38, -38, 0}, translation(scene.objects().getFirst()), 0.001);
    }

    @Test
    void projectWithoutBedSizeCentresEachPlate() throws Exception {
        String modelSettings = """
                <config>
                  <object id="1"><metadata key="name" value="  Cube  "/></object>
                  <plate><metadata key="plater_id" value="1"/>
                    <model_instance><metadata key="object_id" value="1"/></model_instance></plate>
                </config>
                """;
        byte[] file = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(1, 10), item(1, move(500, 500, 3))))
                .entry("Metadata/model_settings.config", modelSettings)
                .build();

        EditorScene scene = read("noBed.3mf", file, P1S);

        SceneObject object = scene.objects().getFirst();
        assertEquals("Cube", object.name());
        assertArrayEquals(new double[]{123, 123, 0}, translation(object), 0.001);
    }

    @Test
    void projectWithoutPlatesIsOnePlate() throws Exception {
        byte[] file = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(1, 10), item(1, null)))
                .entry("Metadata/model_settings.config", "<config><object id=\"1\"/></config>")
                .build();

        EditorScene scene = read("noplates.3mf", file, null);

        assertEquals(List.of(new PreviewPlate(1, null)), scene.plates());
        assertEquals(1, scene.objects().size());
    }

    @Test
    void refusesTooDetailedModels() {
        assertThrows(ModelTooDetailedException.class, () -> read("big.stl", ModelFiles.binaryStl(1001), P1S));
        byte[] file = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(1, 10), item(1, null).repeat(100)))
                .build();
        assertThrows(ModelTooDetailedException.class, () -> read("many.3mf", file, P1S));
    }

    @Test
    void refusesFilesWithoutGeometry() {
        assertThrows(ModelAnalysisException.class, () -> read("empty.stl", ModelFiles.binaryStl(0), P1S));
        byte[] plain = ThreeMfFiles.builder().entry("3D/3dmodel.model", model("millimeter", cube(1, 10), "")).build();
        assertThrows(ModelAnalysisException.class, () -> read("empty.3mf", plain, P1S));
        String modelSettings = """
                <config><plate><metadata key="plater_id" value="1"/></plate></config>
                """;
        byte[] project = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(1, 10), item(1, null)))
                .entry("Metadata/model_settings.config", modelSettings)
                .build();
        assertThrows(ModelAnalysisException.class, () -> read("noObjects.3mf", project, P1S));
        assertThrows(ModelAnalysisException.class, () -> read("broken.3mf", new byte[]{1, 2, 3}, P1S));
    }

    @Test
    void paintedMeshesKeepTheirPaintedSlot() throws Exception {
        EditorScene scene = read("painted.3mf", ThreeMfFiles.paintedProject().build(), P1S);

        List<ScenePart> parts = scene.objects().getFirst().parts();
        assertEquals(List.of(1, 1, 1), parts.stream().map(ScenePart::part).toList());
        assertEquals(List.of(3, 3, 3), parts.stream().map(ScenePart::slot).toList());
        assertEquals(List.of(false, true, true), parts.stream().map(ScenePart::painted).toList());
        assertEquals(List.of(1, 2), parts.stream().filter(ScenePart::painted).map(ScenePart::paintedSlot).toList());
        assertEquals(List.of(10, 1, 1), parts.stream().map(ScenePart::triangleCount).toList());
        assertArrayEquals(new double[]{0, 0, 0, 10, 10, 10}, localBounds(scene.objects().getFirst()), 0.001);
    }

    /** The colour of the slot the object's first part is printed with. */
    private static String colorOf(EditorScene scene, SceneObject object) {
        return scene.slots().get(object.parts().getFirst().slot() - 1).color();
    }
}
