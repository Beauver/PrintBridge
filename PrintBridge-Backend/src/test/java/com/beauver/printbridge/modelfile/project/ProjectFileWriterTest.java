package com.beauver.printbridge.modelfile.project;

import com.beauver.printbridge.modelfile.EditorSceneReader;
import com.beauver.printbridge.modelfile.ModelFileType;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.mesh.EditorScene;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.mesh.PreviewPlate;
import com.beauver.printbridge.modelfile.mesh.SceneObject;
import com.beauver.printbridge.support.ModelFiles;
import com.beauver.printbridge.support.ThreeMfFiles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.beauver.printbridge.support.ThreeMfFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** Writing the web slicer's arrangement as an OrcaSlicer project (#109). */
class ProjectFileWriterTest {

    static final PreviewBed P1S = new PreviewBed(256, 256, 250);
    static final PreviewBed MINI = new PreviewBed(180, 180, 180);
    static final long LIMIT = 100_000;
    static final Pattern ITEM = Pattern.compile("<item\\b[^>]*>");
    static final Pattern OBJECT_ID = Pattern.compile("objectid=\"(\\d+)\"");
    static final Pattern TRANSFORM = Pattern.compile("transform=\"([^\"]*)\"");

    @TempDir
    Path dir;

    final ProjectFileWriter writer = new ProjectFileWriter();
    final EditorSceneReader reader = new EditorSceneReader();

    @BeforeEach
    void setUp() {
        writer.reader = reader;
    }

    private Path write(String name, byte[] content, ProjectLayout layout) throws ModelAnalysisException {
        ModelFileType type = typeOf(name);
        Path target = dir.resolve("out-" + name + ".3mf");
        writer.write(ModelFiles.write(dir, name, content), type, layout, target, LIMIT);
        return target;
    }

    private static ModelFileType typeOf(String name) {
        if (name.endsWith(".stl")) {
            return ModelFileType.STL;
        }
        return ModelFileType.THREE_MF;
    }

    private static LayoutObject at(int buildItem, double x, double y) {
        return new LayoutObject(buildItem, Transform.translation(x, y, 0), Map.of());
    }

    private static String entry(Path file, String name) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) {
                return null;
            }
            return new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Object id and the transform's translation of every build item, in order. */
    private static List<String> items(String model) {
        List<String> items = new ArrayList<>();
        Matcher item = ITEM.matcher(model);
        while (item.find()) {
            Matcher objectId = OBJECT_ID.matcher(item.group());
            Matcher transform = TRANSFORM.matcher(item.group());
            assertTrue(objectId.find() && transform.find());
            String[] numbers = transform.group(1).split(" ");
            items.add(objectId.group(1) + "@" + number(numbers[9]) + "," + number(numbers[10]));
        }
        return items;
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return fail("Not a number in a transform: " + text);
        }
    }

    private EditorScene readBack(Path file, PreviewBed bed) throws ModelAnalysisException {
        return reader.read(file, ModelFileType.THREE_MF, bed, LIMIT);
    }

    @Test
    void projectKeepsEverythingButTheLayout() throws Exception {
        ProjectLayout layout = new ProjectLayout(P1S, List.of(
                new LayoutPlate("Front", List.of(at(1, 50, 60))),
                new LayoutPlate("", List.of(at(0, 100, 100), at(2, 150, 120)))), Map.of(), List.of(), 0);

        Path file = write("project.3mf", ThreeMfFiles.bambuProject().build(), layout);

        // Plate 2 sits 1.2 beds to the right (two plates: two columns).
        assertEquals(List.of("2@407.2,100.0", "2@50.0,60.0", "4@457.2,120.0"),
                items(entry(file, "3D/3dmodel.model")));
        assertNull(entry(file, "Metadata/slice_info.config"));
        assertTrue(entry(file, "3D/Objects/object_1.model").contains("<object id=\"5\""));
        String settings = entry(file, "Metadata/model_settings.config");
        assertTrue(settings.contains("modifier_part"), "objects and parts stay");
        assertEquals(2, settings.split("<plate>").length - 1);
        EditorScene scene = readBack(file, P1S);
        assertEquals(List.of(new PreviewPlate(1, "Front"), new PreviewPlate(2, null)), scene.plates());
        assertEquals(List.of(1, 2, 2), scene.objects().stream().map(SceneObject::plate).toList());
        // Read back on the same bed, every object is where the editor put it.
        SceneObject front = scene.objects().getFirst();
        assertEquals(1, front.buildItem());
        assertArrayEquals(new double[]{50, 60}, new double[]{front.placement()[9], front.placement()[10]}, 0.001);
        SceneObject big = scene.objects().get(2);
        assertArrayEquals(new double[]{150, 120}, new double[]{big.placement()[9], big.placement()[10]}, 0.001);
    }

    @Test
    void plateKeepsItsOwnSettingsAndNewPlatesShareThePlateMaps() throws Exception {
        String settings = """
                <?xml version="1.0" encoding="UTF-8"?>
                <config>
                  <object id="2"><metadata key="name" value="A"/></object>
                  <plate>
                    <metadata key="plater_id" value="1"/>
                    <metadata key="thumbnail_file" value="Metadata/plate_1.png"/>
                    <metadata key="filament_maps" value="1 2"/>
                    <model_instance>
                      <metadata key="object_id" value="2"/>
                      <metadata key="instance_id" value="0"/>
                      <metadata key="identify_id" value="171"/>
                    </model_instance>
                  </plate>
                  <assemble/>
                </config>
                """;
        byte[] project = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter", cube(2, 10), item(2, move(0, 0, 0))
                        + item(2, move(20, 0, 0))))
                .entry("Metadata/model_settings.config", settings)
                .entry("Metadata/plate_1.gcode", "G28")
                .build();
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate("A", List.of(at(0, 10, 10))),
                new LayoutPlate("B", List.of(at(1, 10, 10)))), Map.of(), List.of(), 0);

        Path file = write("maps.3mf", project, layout);

        String written = entry(file, "Metadata/model_settings.config");
        String[] plates = written.split("<plate>");
        assertTrue(plates[1].contains("thumbnail_file"));
        assertTrue(plates[1].contains("value=\"171\""), "the instance keeps its identity");
        assertFalse(plates[2].contains("thumbnail_file"));
        assertTrue(plates[2].contains("filament_maps"));
        assertTrue(written.indexOf("<plate>") < written.indexOf("<assemble"), "plates stay before the assembly");
        assertNull(entry(file, "Metadata/plate_1.gcode"));
    }

    @Test
    void leftOutItemsAreRemovedAndInstancesRenumbered() throws Exception {
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(1, 40, 40)))),
                Map.of(), List.of(), 0);

        Path file = write("project.3mf", ThreeMfFiles.bambuProject().build(), layout);

        assertEquals(List.of("2@40.0,40.0"), items(entry(file, "3D/3dmodel.model")));
        String settings = entry(file, "Metadata/model_settings.config");
        assertTrue(settings.contains("<metadata key=\"instance_id\" value=\"0\"/>"));
        assertFalse(settings.contains("<metadata key=\"instance_id\" value=\"1\"/>"));
        assertEquals(1, readBack(file, P1S).objects().size());
    }

    @Test
    void changesTheProjectSettings() throws Exception {
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(0, 40, 40)))),
                Map.of("sparse_infill_density", "40%", "wall_loops", "4"), List.of(), 0);

        Path file = write("project.3mf", ThreeMfFiles.bambuProject().build(), layout);

        String settings = entry(file, "Metadata/project_settings.config");
        assertTrue(settings.contains("\"sparse_infill_density\" : \"40%\""));
        assertTrue(settings.contains("\"wall_loops\" : \"4\""));
        assertTrue(settings.contains("\"filament_type\""), "the rest stays");
    }

    @Test
    void platesFollowTheGridOfTheBed() throws Exception {
        List<LayoutPlate> plates = new ArrayList<>();
        for (int item = 0; item < 3; item++) {
            plates.add(new LayoutPlate(null, List.of(at(item, 10, 10))));
        }
        ProjectLayout layout = new ProjectLayout(MINI, plates, Map.of(), List.of(), 0);

        Path file = write("project.3mf", ThreeMfFiles.bambuProject().build(), layout);

        // Three plates: two columns; plate 3 starts the second row, towards -y.
        assertEquals(List.of("2@10.0,10.0", "2@226.0,10.0", "4@10.0,-206.0"),
                items(entry(file, "3D/3dmodel.model")));
    }

    @Test
    void stlBecomesANewProject() throws Exception {
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate("Only <one>", List.of(at(0, 128, 128)))),
                Map.of(), List.of(), 0);

        Path file = write("cube.stl", ModelFiles.cubeStl(10), layout);

        assertEquals(SourceKind.SLICER_PROJECT, writer.getSourceKind(file, ModelFileType.THREE_MF));
        assertTrue(entry(file, "3D/3dmodel.model").contains("BambuStudio:3mfVersion"));
        assertTrue(entry(file, "Metadata/model_settings.config").contains("Only &lt;one&gt;"));
        assertEquals(List.of("2@128.0,128.0"), items(entry(file, "3D/3dmodel.model")));
        EditorScene scene = readBack(file, P1S);
        assertEquals(List.of(new PreviewPlate(1, "Only <one>")), scene.plates());
        assertEquals("Object 1", scene.objects().getFirst().name());
        assertEquals(12, scene.triangleCount());
    }

    @Test
    void plainThreeMfBecomesANewProjectWithItsPartsOnPlates() throws Exception {
        byte[] plain = ThreeMfFiles.builder()
                .entry("3D/3dmodel.model", model("millimeter",
                        cube(1, 10) + cube(2, 5) + components(3, new String[]{"1", null, null},
                                new String[]{"2", null, move(20, 0, 0)}),
                        item(3, move(0, 0, 0)) + item(1, move(50, 0, 0))))
                .build();
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(1, 40, 40))),
                new LayoutPlate(null, List.of(at(0, 60, 60)))), Map.of(), List.of(), 0);

        Path file = write("plain.3mf", plain, layout);

        EditorScene scene = readBack(file, P1S);
        assertEquals(2, scene.plates().size());
        SceneObject twoParts = scene.objects().stream().filter(object -> object.plate() == 2).findFirst()
                .orElseThrow();
        assertEquals(2, twoParts.parts().size());
        assertEquals(36, scene.triangleCount());
    }

    @Test
    void refusesLayoutsThatDontFitTheModel() {
        byte[] project = ThreeMfFiles.bambuProject().build();
        ProjectLayout unknown = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(7, 0, 0)))),
                Map.of(), List.of(), 0);
        ProjectLayout twice = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(0, 0, 0))),
                new LayoutPlate(null, List.of(at(0, 5, 5)))), Map.of(), List.of(), 0);
        ProjectLayout empty = new ProjectLayout(P1S, List.of(), Map.of(), List.of(), 0);

        assertThrows(InvalidLayoutException.class, () -> write("a.3mf", project, unknown));
        assertThrows(InvalidLayoutException.class, () -> write("b.3mf", project, twice));
        assertThrows(InvalidLayoutException.class, () -> write("c.3mf", project, empty));
        assertThrows(InvalidLayoutException.class, () -> write("d.stl", ModelFiles.cubeStl(10), twice));
        assertThrows(InvalidLayoutException.class, () -> write("e.stl", ModelFiles.cubeStl(10), empty));
    }

    @Test
    void refusesModelsTheEditorCantOpen() {
        ProjectLayout layout = new ProjectLayout(P1S, List.of(new LayoutPlate(null, List.of(at(0, 0, 0)))),
                Map.of(), List.of(), 0);

        assertThrows(ModelTooDetailedException.class, () -> {
            Path target = dir.resolve("big.3mf");
            writer.write(ModelFiles.write(dir, "big.stl", ModelFiles.binaryStl(50)), ModelFileType.STL, layout,
                    target, 10);
        });
        assertThrows(ModelAnalysisException.class, () -> write("broken.3mf", ModelFiles.zip("nothing.txt"), layout));
        assertEquals(SourceKind.PLAIN_MODEL,
                writer.getSourceKind(dir.resolve("missing.3mf"), ModelFileType.THREE_MF));
        assertEquals(SourceKind.PLAIN_MODEL,
                writer.getSourceKind(ModelFiles.write(dir, "plain.stl", ModelFiles.cubeStl(10)), ModelFileType.STL));
    }
}
